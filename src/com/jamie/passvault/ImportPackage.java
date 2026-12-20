package com.jamie.passvault;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Keyo-package.zip 导入策略（Jamie 定版）：清空数据/换机后库里
 *  没有隐藏凭证时的恢复备用方案。用户把 .keyo 加密文件与名为
 *  key 的凭证文本文件打包成 zip，导入按内容识别：zip 内
 *  .keyo + key（或 key.txt）→ 用 key 内容解密，不弹密码框；
 *  只有 .keyo → 走现有隐藏凭证自动/手动；多个数据文件优先
 *  .keyo。key 只读进内存用完即擦，绝不落盘、不进日志。
 *  防路径穿越（条目名校验）+ 解压上限（条目数/单文件/总量）。 */
public final class ImportPackage {
    static final int MAX_ENTRIES = 1000;
    static final long MAX_DATA_BYTES = 512L * 1024 * 1024;
    static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;
    static final int MAX_KEY_BYTES = 4096;

    public static final int ERR_BAD_ZIP = 1;
    public static final int ERR_NO_DATA = 2;
    public static final int ERR_UNSAFE = 3;
    public static final int ERR_TOO_LARGE = 4;

    public static final class PackageException extends Exception {
        public final int code;
        PackageException(int code, String msg) {
            super(msg);
            this.code = code;
        }
    }

    public static final class Result {
        public final File dataFile;   // 提取出的数据文件（.keyo/csv/json）
        public final String dataName; // zip 内原名
        public final char[] key;      // key 文件内容，无则 null；用完擦除
        Result(File dataFile, String dataName, char[] key) {
            this.dataFile = dataFile;
            this.dataName = dataName;
            this.key = key;
        }
        public boolean hasKey() { return key != null && key.length > 0; }
    }

    private ImportPackage() { }

    /** 按内容 magic 判断 zip（PK\x03\x04 普通 / PK\x05\x06 空包 /
     *  PK\x07\x08 分卷），不看扩展名。 */
    public static boolean isZip(byte[] head) {
        if (head == null || head.length < 4) return false;
        if (head[0] != 'P' || head[1] != 'K') return false;
        int a = head[2] & 0xFF, b = head[3] & 0xFF;
        return (a == 3 && b == 4) || (a == 5 && b == 6)
                || (a == 7 && b == 8);
    }

    /** 条目名安全校验：拒绝绝对路径、盘符、.. 穿越段、反斜杠穿越。 */
    static boolean isSafeEntryName(String name) {
        if (name == null || name.isEmpty()) return false;
        if (name.startsWith("/") || name.startsWith("\\")) return false;
        if (name.length() >= 2 && name.charAt(1) == ':') return false;
        String norm = name.replace('\\', '/');
        for (String seg : norm.split("/"))
            if (seg.equals("..")) return false;
        return true;
    }

    static String baseName(String name) {
        String norm = name.replace('\\', '/');
        int slash = norm.lastIndexOf('/');
        return slash >= 0 ? norm.substring(slash + 1) : norm;
    }

    static boolean isKeyName(String base) {
        String b = base.toLowerCase(Locale.ROOT);
        return b.equals("key") || b.equals("key.txt");
    }

    /** 数据文件优先级：.keyo 最高，其次 .json，再 .csv；非数据 -1。 */
    static int dataPriority(String base) {
        String b = base.toLowerCase(Locale.ROOT);
        if (b.endsWith(".keyo")) return 3;
        if (b.endsWith(".json")) return 2;
        if (b.endsWith(".csv")) return 1;
        return -1;
    }

    /** 候选排序：优先级高者胜；同级浅路径胜，再按名稳定排序。 */
    private static boolean better(ZipEntry cand, ZipEntry cur,
            boolean key) {
        if (cur == null) return true;
        if (!key) {
            int pc = dataPriority(baseName(cand.getName()));
            int pu = dataPriority(baseName(cur.getName()));
            if (pc != pu) return pc > pu;
        }
        int dc = depth(cand.getName()), du = depth(cur.getName());
        if (dc != du) return dc < du;
        return cand.getName().compareTo(cur.getName()) < 0;
    }

    private static int depth(String name) {
        int d = 0;
        for (int i = 0; i < name.length(); i++)
            if (name.charAt(i) == '/' || name.charAt(i) == '\\') d++;
        return d;
    }

    /** 解析 Keyo-package.zip：选数据文件提取到 dataOut（流式，
     *  不整包塞内存），key 读进内存。失败抛带 code 的异常，
     *  调用方按 code 给人话提示；失败时 dataOut 已清理。 */
    public static Result extract(File zipFile, File dataOut)
            throws Exception {
        ZipFile zip;
        try {
            zip = new ZipFile(zipFile);
        } catch (ZipException e) {
            throw new PackageException(ERR_BAD_ZIP, "bad zip");
        }
        try {
            ZipEntry dataEntry = null, keyEntry = null;
            long total = 0;
            int count = 0;
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (++count > MAX_ENTRIES)
                    throw new PackageException(ERR_TOO_LARGE,
                            "too many entries");
                if (!isSafeEntryName(e.getName()))
                    throw new PackageException(ERR_UNSAFE,
                            "unsafe entry name");
                if (e.isDirectory()) continue;
                long size = e.getSize();
                if (size > 0) {
                    total += size;
                    if (total > MAX_TOTAL_BYTES)
                        throw new PackageException(ERR_TOO_LARGE,
                                "package too large");
                }
                String base = baseName(e.getName());
                if (isKeyName(base)) {
                    if (better(e, keyEntry, true)) keyEntry = e;
                } else if (dataPriority(base) > 0) {
                    if (better(e, dataEntry, false)) dataEntry = e;
                }
            }
            if (dataEntry == null)
                throw new PackageException(ERR_NO_DATA, "no data file");
            if (dataEntry.getSize() > MAX_DATA_BYTES)
                throw new PackageException(ERR_TOO_LARGE,
                        "data file too large");

            char[] key = null;
            if (keyEntry != null) {
                byte[] raw = readCapped(zip, keyEntry, MAX_KEY_BYTES);
                String text = new String(raw, StandardCharsets.UTF_8);
                java.util.Arrays.fill(raw, (byte) 0);
                // 容忍 BOM 与首尾空白换行（文本编辑器存 key 常见）
                if (text.startsWith("\uFEFF")) text = text.substring(1);
                text = text.trim();
                if (!text.isEmpty()) key = text.toCharArray();
            }

            try (InputStream in = zip.getInputStream(dataEntry);
                    FileOutputStream out =
                            new FileOutputStream(dataOut)) {
                byte[] buf = new byte[65536];
                long written = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    written += n;
                    if (written > MAX_DATA_BYTES)
                        throw new PackageException(ERR_TOO_LARGE,
                                "data file too large");
                    out.write(buf, 0, n);
                }
                out.getFD().sync();
            } catch (Exception e) {
                dataOut.delete();
                if (key != null) java.util.Arrays.fill(key, '\0');
                if (e instanceof PackageException) throw e;
                if (e instanceof ZipException)
                    throw new PackageException(ERR_BAD_ZIP, "bad zip");
                throw e;
            }
            return new Result(dataOut, dataEntry.getName(), key);
        } finally {
            try { zip.close(); } catch (Exception ignored) { }
        }
    }

    private static byte[] readCapped(ZipFile zip, ZipEntry entry,
            int cap) throws Exception {
        try (InputStream in = zip.getInputStream(entry)) {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > cap)
                    throw new PackageException(ERR_TOO_LARGE,
                            "key file too large");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (ZipException e) {
            throw new PackageException(ERR_BAD_ZIP, "bad zip");
        }
    }
}
