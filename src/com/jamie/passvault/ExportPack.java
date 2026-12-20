package com.jamie.passvault;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** v4 二进制打包内层（zip 结构）：data.csv/data.json 只装条目
 *  文字，头像列/字段写 "sha256:<hex>" 引用；头像本体独立二进制
 *  文件 avatars/<hash>.jpg 按内容哈希去重，多条目共用同一头像
 *  只存一份，资料头像同理。不再 base64 塞 JSON（涨三分之一），
 *  配合 ExportCrypto 分块流式加密，导出边打包边加密、导入
 *  流式解密解包，内存不随包大小线性涨。
 *
 *  解包防护：条目名白名单（meta.json / data.csv|data.json /
 *  avatars/<64位hex>.jpg）防路径穿越；条目数、总大小、单文件
 *  上限防压缩包弹；头像逐个验 sha256 与文件名一致。 */
public final class ExportPack {
    public static final String REF_PREFIX = "sha256:";
    static final int MAX_ENTRIES = 100000;
    static final long MAX_TOTAL = 256L * 1024 * 1024;
    static final long MAX_DATA = 64L * 1024 * 1024;
    static final long MAX_AVATAR = 2L * 1024 * 1024;
    static final long MAX_META = 65536;

    private ExportPack() { }

    public static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return hex(md.digest(bytes));
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xFF));
        return sb.toString();
    }

    public static boolean isRef(String s) {
        return s != null && s.startsWith(REF_PREFIX)
                && s.length() == REF_PREFIX.length() + 64
                && s.substring(REF_PREFIX.length())
                        .matches("[0-9a-f]{64}");
    }

    public static String refHash(String ref) {
        return isRef(ref) ? ref.substring(REF_PREFIX.length()) : null;
    }

    /** 导出收集器：头像字节按哈希落临时文件去重，返回引用串。
     *  同一头像被多条目/资料引用只写一份文件。 */
    public static final class AvatarCollector
            implements ExportPayload.AvatarSink {
        public final File dir;
        public final Map<String, File> files = new TreeMap<>();
        public int refs = 0;

        public AvatarCollector(File dir) throws IOException {
            this.dir = dir;
            if (!dir.exists() && !dir.mkdirs())
                throw new IOException("cannot create pack temp dir");
        }

        @Override public String ref(byte[] bytes) throws Exception {
            String hash = sha256Hex(bytes);
            refs++;
            if (!files.containsKey(hash)) {
                File f = new File(dir, hash + ".jpg");
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(bytes);
                }
                files.put(hash, f);
            }
            return REF_PREFIX + hash;
        }
    }

    /** 打包写出（不关 out，调用方收尾）：meta + data 压缩，
     *  头像 JPEG 已压缩用 STORED 二进制原样存，流式拷贝。 */
    public static void writePack(OutputStream out, String kind,
            byte[] dataText, Map<String, File> avatarFiles)
            throws Exception {
        ZipOutputStream zip = new ZipOutputStream(out);
        byte[] meta = ("{\"keyoPack\":4,\"kind\":\"" + kind + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        zip.putNextEntry(new ZipEntry("meta.json"));
        zip.write(meta);
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry(
                "json".equals(kind) ? "data.json" : "data.csv"));
        zip.write(dataText);
        zip.closeEntry();
        if (avatarFiles != null) {
            for (Map.Entry<String, File> e
                    : new TreeMap<>(avatarFiles).entrySet()) {
                File f = e.getValue();
                ZipEntry entry = new ZipEntry(
                        "avatars/" + e.getKey() + ".jpg");
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(f.length());
                entry.setCrc(crc32(f));
                zip.putNextEntry(entry);
                try (InputStream in = new FileInputStream(f)) {
                    copy(in, zip);
                }
                zip.closeEntry();
            }
        }
        zip.finish();
        zip.flush();
    }

    public static final class Result {
        public final String kind;
        public final File dataFile;
        /** hash -> 头像文件（已验哈希）。 */
        public final Map<String, File> avatars;
        Result(String kind, File dataFile, Map<String, File> avatars) {
            this.kind = kind;
            this.dataFile = dataFile;
            this.avatars = avatars;
        }
    }

    /** 流式解包到 destDir：白名单条目名、大小上限、哈希校验。
     *  任一异常抛出，调用方删临时目录、不动现有数据。 */
    public static Result readPack(InputStream in, File destDir)
            throws Exception {
        if (!destDir.exists() && !destDir.mkdirs())
            throw new IOException("cannot create unpack temp dir");
        File avatarDir = new File(destDir, "avatars");
        String kind = null;
        File dataFile = null;
        String dataEntry = null;
        Map<String, File> avatars = new HashMap<>();
        Set<String> seen = new HashSet<>();
        long total = 0;
        int entries = 0;
        ZipInputStream zip = new ZipInputStream(in);
        ZipEntry entry;
        byte[] buf = new byte[65536];
        while ((entry = zip.getNextEntry()) != null) {
            if (++entries > MAX_ENTRIES)
                throw new IOException("too many entries in pack");
            String name = entry.getName();
            if (!seen.add(name))
                throw new IOException("duplicate entry in pack: " + name);
            if ("meta.json".equals(name)) {
                byte[] meta = readEntry(zip, buf, MAX_META, name);
                total += meta.length;
                String text = new String(meta, StandardCharsets.UTF_8);
                if (text.contains("\"kind\":\"json\"")) kind = "json";
                else if (text.contains("\"kind\":\"csv\"")) kind = "csv";
                else throw new IOException("bad pack meta");
            } else if ("data.csv".equals(name)
                    || "data.json".equals(name)) {
                if (dataFile != null)
                    throw new IOException("duplicate data entry in pack");
                dataEntry = name;
                dataFile = new File(destDir, "data.txt");
                total += writeEntry(zip, buf, dataFile, MAX_DATA, name,
                        null);
            } else if (name.matches("avatars/[0-9a-f]{64}\\.jpg")) {
                String hash = name.substring(8, 72);
                if (!avatarDir.exists() && !avatarDir.mkdirs())
                    throw new IOException("cannot create avatar temp dir");
                File f = new File(avatarDir, hash + ".jpg");
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                total += writeEntry(zip, buf, f, MAX_AVATAR, name, md);
                if (!hash.equals(hex(md.digest())))
                    throw new IOException(
                            "avatar hash mismatch in pack");
                avatars.put(hash, f);
            } else {
                // 白名单外一律拒绝：路径穿越/陌生条目不落盘
                throw new IOException("unexpected entry in pack: " + name);
            }
            if (total > MAX_TOTAL)
                throw new IOException("pack too large");
            zip.closeEntry();
        }
        // 排空解密流：zip 条目读完不等于容器完整，末块帧
        // 截断/尾随数据要读到流尾才暴露（分块 AAD 校验）
        int drained;
        while ((drained = in.read(buf)) > 0) {
            total += drained;
            if (total > MAX_TOTAL)
                throw new IOException("pack too large");
        }
        if (kind == null || dataFile == null)
            throw new IOException("incomplete pack: missing meta/data");
        if (!dataEntry.equals("json".equals(kind)
                ? "data.json" : "data.csv"))
            throw new IOException("pack kind/data mismatch");
        return new Result(kind, dataFile, avatars);
    }

    private static byte[] readEntry(ZipInputStream zip, byte[] buf,
            long limit, String name) throws IOException {
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        int n;
        while ((n = zip.read(buf)) > 0) {
            if (out.size() + n > limit)
                throw new IOException("pack entry too large: " + name);
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static long writeEntry(ZipInputStream zip, byte[] buf,
            File dest, long limit, String name, MessageDigest md)
            throws IOException {
        long written = 0;
        try (FileOutputStream out = new FileOutputStream(dest)) {
            int n;
            while ((n = zip.read(buf)) > 0) {
                written += n;
                if (written > limit)
                    throw new IOException(
                            "pack entry too large: " + name);
                if (md != null) md.update(buf, 0, n);
                out.write(buf, 0, n);
            }
        }
        return written;
    }

    private static long crc32(File f) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        }
        return crc.getValue();
    }

    private static void copy(InputStream in, OutputStream out)
            throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    /** 递归删临时目录（打包/解包暂存，含头像明文，用完即删）。 */
    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
