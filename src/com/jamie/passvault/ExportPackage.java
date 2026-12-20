package com.jamie.passvault;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Keyo-package.zip 导出（Jamie 定版，与 ImportPackage 配对）：
 *  清空数据/换机后无隐藏凭证时的恢复备用方案。产物 zip 内含
 *  .keyo（v4 二进制打包加密备份）+ key（隐藏凭证密码文本），
 *  导入自动读 key 解密，包内隐藏凭证恢复为当前凭证。
 *  流式打包：.keyo 边分块加密边写 zip 条目，不整包塞内存；
 *  key 只写进包内条目，绝不进日志。包内 key 等同密码，
 *  导出前由界面明确警告、用户确认才导出。 */
public final class ExportPackage {
    public static final String PACKAGE_NAME = "Keyo-package.zip";
    public static final String KEY_ENTRY = "key";

    /** 把 .keyo 容器流式写到给定流（不关流，调用方收尾）。 */
    public interface KeyoWriter {
        void write(OutputStream out) throws Exception;
    }

    private ExportPackage() { }

    /** 无可用凭证拦截口径：恢复包靠 key 解密，没凭证/弱凭证
     *  不许导出，先引导生成（界面与 harness 同一份判断）。 */
    public static boolean credentialUsable(char[] credential) {
        return credential != null && credential.length >= 8;
    }

    /** 写恢复包到 out（finish+flush，不关 out，调用方 sync/close）。
     *  keyoName 只取文件名段且必须 .keyo 结尾，防条目名穿越。 */
    public static void writeRecoveryPackage(OutputStream out,
            String keyoName, char[] credential, KeyoWriter writer)
            throws Exception {
        if (!credentialUsable(credential))
            throw new IllegalStateException("no usable credential");
        if (writer == null)
            throw new IllegalStateException("no keyo writer");
        String entryName = safeKeyoEntryName(keyoName);
        ZipOutputStream zip = new ZipOutputStream(out);
        // .keyo 已加密不可压，key 极小：不压缩省 CPU，体积几乎不变
        zip.setLevel(Deflater.NO_COMPRESSION);
        zip.putNextEntry(new ZipEntry(entryName));
        writer.write(zip);
        zip.closeEntry();
        byte[] keyBytes = new String(credential)
                .getBytes(StandardCharsets.UTF_8);
        try {
            zip.putNextEntry(new ZipEntry(KEY_ENTRY));
            zip.write(keyBytes);
            zip.closeEntry();
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }
        zip.finish();
        zip.flush();
    }

    static String safeKeyoEntryName(String name) throws IOException {
        String base = name == null ? "" : name.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")
                || !base.toLowerCase(java.util.Locale.ROOT)
                        .endsWith(".keyo"))
            throw new IOException("bad keyo entry name");
        return base;
    }
}
