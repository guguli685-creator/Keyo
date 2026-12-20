package com.jamie.passvault;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** 离线同步桌面 harness：合并/编解码/加密帧/loopback 双端完整同步。
 *  运行：javac 编译 src 的 Vault/SyncCore/SyncCrypto/SyncEngine +
 *  tests/stubs + 本文件后 java com.jamie.passvault.SyncHarness */
public class SyncHarness {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("PASS " + name); }
        else { failed++; System.out.println("FAIL " + name); }
    }
    static void checkEq(String name, Object a, Object b) {
        check(name + " [" + a + " vs " + b + "]",
                a == null ? b == null : a.equals(b));
    }

    static Vault.Item item(String id, String title, long rev, long updatedAt) {
        Vault.Item i = new Vault.Item();
        i.id = id; i.type = "login"; i.title = title;
        i.user = title + "@example.com"; i.pass = "pw-" + title;
        i.rev = rev; i.updatedAt = updatedAt; i.origin = "dev";
        return i;
    }
    static Vault.Folder folder(String id, String name, long rev, long updatedAt) {
        Vault.Folder f = new Vault.Folder();
        f.id = id; f.name = name; f.rev = rev; f.updatedAt = updatedAt;
        f.origin = "dev";
        return f;
    }
    static SyncCore.Snapshot snap(Vault.Item... items) {
        SyncCore.Snapshot s = new SyncCore.Snapshot();
        s.items.addAll(Arrays.asList(items));
        return s;
    }
    static Vault.Item find(List<Vault.Item> items, String id) {
        for (Vault.Item i : items) if (i.id.equals(id)) return i;
        return null;
    }
    static int visibleCount(List<Vault.Item> items) {
        int n = 0;
        for (Vault.Item i : items) if (!i.deleted) n++;
        return n;
    }

    static void mergeTests() throws Exception {
        // 新增双向复制
        SyncCore.MergeResult r = SyncCore.merge(
                snap(item("a", "A", 1, 100)), snap(item("b", "B", 1, 100)));
        checkEq("merge add both ways", visibleCount(r.items), 2);
        checkEq("merge added count", r.added, 1);

        // rev 高者胜
        Vault.Item older = item("a", "Old", 1, 9999);
        Vault.Item newer = item("a", "New", 2, 1);
        r = SyncCore.merge(snap(older), snap(newer));
        checkEq("higher rev wins", find(r.items, "a").title, "New");
        checkEq("updated count", r.updated, 1);
        r = SyncCore.merge(snap(newer), snap(older));
        checkEq("higher rev wins reversed", find(r.items, "a").title, "New");
        checkEq("no update when local newer", r.updated, 0);

        // 删除墓碑传播 + 防复活
        Vault.Item alive = item("a", "A", 1, 100);
        Vault.Item tomb = item("a", "A", 2, 200);
        tomb.deleted = true;
        r = SyncCore.merge(snap(alive), snap(tomb));
        check("tombstone wins", find(r.items, "a").deleted);
        checkEq("deleted count", r.deleted, 1);
        SyncCore.Snapshot afterDelete = new SyncCore.Snapshot();
        afterDelete.items.addAll(r.items);
        SyncCore.MergeResult r2 = SyncCore.merge(afterDelete, snap(alive));
        check("tombstone prevents resurrection", find(r2.items, "a").deleted);

        // 一方无墓碑复制（防复活的另一半）
        r = SyncCore.merge(snap(), snap(tomb));
        check("tombstone copied to empty side",
                r.items.size() == 1 && r.items.get(0).deleted);
        checkEq("tombstone copy not counted added", r.added, 0);

        // 同 rev 双改冲突副本 + 幂等 + 对称
        Vault.Item editA = item("a", "Alpha", 2, 300);
        Vault.Item editB = item("a", "Beta", 2, 200);
        SyncCore.MergeResult m1 = SyncCore.merge(snap(editA), snap(editB));
        SyncCore.MergeResult m2 = SyncCore.merge(snap(editB), snap(editA));
        checkEq("conflict winner by updatedAt", find(m1.items, "a").title, "Alpha");
        checkEq("conflict count", m1.conflicts, 1);
        checkEq("conflict copy exists", visibleCount(m1.items), 2);
        boolean copyTitled = false;
        for (Vault.Item i : m1.items)
            if (i.title.equals("Beta" + SyncCore.CONFLICT_SUFFIX)) copyTitled = true;
        check("conflict copy title", copyTitled);
        checkEq("merge symmetric hash", m1.mergedHash, m2.mergedHash);
        SyncCore.Snapshot mergedSnap = new SyncCore.Snapshot();
        mergedSnap.items.addAll(m1.items);
        SyncCore.MergeResult again = SyncCore.merge(mergedSnap,
                SyncCore.cloneSnapshot(mergedSnap));
        checkEq("idempotent remerge hash", again.mergedHash, m1.mergedHash);
        checkEq("idempotent no new conflict", again.conflicts, 0);
        checkEq("idempotent no duplicate copy", visibleCount(again.items), 2);
        // 败者旧快照再同步不重复生成副本
        SyncCore.MergeResult stale = SyncCore.merge(mergedSnap, snap(editB));
        checkEq("stale loser no duplicate copy", visibleCount(stale.items), 2);
        checkEq("stale loser hash stable", stale.mergedHash, m1.mergedHash);

        // 同 rev updatedAt 相同按哈希定胜者且对称
        Vault.Item tieA = item("a", "TieA", 2, 500);
        Vault.Item tieB = item("a", "TieB", 2, 500);
        SyncCore.MergeResult t1 = SyncCore.merge(snap(tieA), snap(tieB));
        SyncCore.MergeResult t2 = SyncCore.merge(snap(tieB), snap(tieA));
        checkEq("hash tiebreak symmetric", t1.mergedHash, t2.mergedHash);
        checkEq("hash tiebreak winner same",
                find(t1.items, "a").title, find(t2.items, "a").title);

        // 删除对编辑同 rev 保留编辑
        Vault.Item del = item("a", "A", 2, 900);
        del.deleted = true;
        Vault.Item edit = item("a", "Edited", 2, 100);
        r = SyncCore.merge(snap(del), snap(edit));
        check("delete vs edit keeps edit", !find(r.items, "a").deleted
                && find(r.items, "a").title.equals("Edited"));
        checkEq("delete vs edit conflict counted", r.conflicts, 1);
        checkEq("delete vs edit no copy", visibleCount(r.items), 1);

        // 内容相同元数据收敛
        Vault.Item metaA = item("a", "Same", 2, 100);
        metaA.origin = "aaa";
        Vault.Item metaB = item("a", "Same", 2, 200);
        metaB.origin = "bbb";
        SyncCore.MergeResult mm1 = SyncCore.merge(snap(metaA), snap(metaB));
        SyncCore.MergeResult mm2 = SyncCore.merge(snap(metaB), snap(metaA));
        checkEq("meta converge hash", mm1.mergedHash, mm2.mergedHash);
        checkEq("meta converge no conflict", mm1.conflicts, 0);
        checkEq("meta converge no update count", mm1.updated, 0);

        // 文件夹合并 + 删除文件夹条目回未分类
        SyncCore.Snapshot local = snap(item("a", "A", 1, 100));
        local.items.get(0).folderId = "f1";
        local.folders.add(folder("f1", "google", 1, 100));
        SyncCore.Snapshot remote = snap(item("a", "A", 1, 100));
        remote.items.get(0).folderId = "f1";
        Vault.Folder deadFolder = folder("f1", "google", 2, 200);
        deadFolder.deleted = true;
        remote.folders.add(deadFolder);
        r = SyncCore.merge(local, remote);
        check("folder tombstone wins", r.folders.get(0).deleted);
        checkEq("item back to uncategorized", find(r.items, "a").folderId, "");
        SyncCore.Snapshot mergedFolderSnap = new SyncCore.Snapshot();
        mergedFolderSnap.items.addAll(r.items);
        mergedFolderSnap.folders.addAll(r.folders);
        SyncCore.MergeResult folderAgain = SyncCore.merge(mergedFolderSnap,
                SyncCore.cloneSnapshot(mergedFolderSnap));
        checkEq("folder cleanup idempotent", folderAgain.mergedHash, r.mergedHash);

        // 文件夹同 rev 分叉定胜者不生成副本
        SyncCore.Snapshot fl = new SyncCore.Snapshot();
        fl.folders.add(folder("f1", "Work", 2, 300));
        SyncCore.Snapshot fr = new SyncCore.Snapshot();
        fr.folders.add(folder("f1", "Home", 2, 200));
        r = SyncCore.merge(fl, fr);
        checkEq("folder conflict winner", r.folders.get(0).name, "Work");
        checkEq("folder no copy", r.folders.size(), 1);

        // 快照编解码往返（含墓碑/备注/绑定/头像）
        SyncCore.Snapshot original = snap(item("a", "标题", 3, 12345));
        Vault.Item oi = original.items.get(0);
        oi.notes.add("第一条备注");
        oi.notes.add("第二条\n多行");
        oi.syncNote();
        oi.totpBindId = "bind-1";
        oi.folderId = "f1";
        oi.avatar = "a-abc123.jpg";
        oi.fav = true;
        Vault.Item dead = item("d", "Dead", 5, 999);
        dead.deleted = true;
        original.items.add(dead);
        original.folders.add(folder("f1", "google", 2, 222));
        original.avatars.put("a-abc123.jpg", new byte[]{1, 2, 3, 4, 5});
        byte[] encoded = SyncCore.encodeSnapshot(original);
        SyncCore.Snapshot decoded = SyncCore.decodeSnapshot(encoded);
        checkEq("snapshot roundtrip hash",
                SyncCore.recordsHash(decoded.items, decoded.folders),
                SyncCore.recordsHash(original.items, original.folders));
        checkEq("snapshot avatar roundtrip",
                decoded.avatars.get("a-abc123.jpg").length, 5);
        check("snapshot tombstone roundtrip", find(decoded.items, "d").deleted);
        checkEq("snapshot notes roundtrip",
                find(decoded.items, "a").notes.size(), 2);

        // 隐藏凭证同步：标记+选中状态编解码与合并收敛
        Vault.Item credItem = item("cred1",
                ExportRecord.CREDENTIAL_TITLE, 2, 500);
        credItem.user = ExportRecord.CREDENTIAL_USER;
        credItem.systemCredential = true;
        SyncCore.Snapshot credSnap = snap(credItem);
        credSnap.exportRecordId = "cred1";
        credSnap.exportRecordSource = ExportRecord.SOURCE_RANDOM;
        credSnap.exportRecordRev = 3;
        credSnap.exportRecordUpdatedAt = 600;
        credSnap.exportRecordOrigin = "devA";
        SyncCore.Snapshot credDecoded = SyncCore.decodeSnapshot(
                SyncCore.encodeSnapshot(credSnap));
        check("sync credential flag roundtrip",
                find(credDecoded.items, "cred1").systemCredential
                && ExportRecord.isHiddenCredential(
                        find(credDecoded.items, "cred1")));
        check("sync credential selection roundtrip",
                "cred1".equals(credDecoded.exportRecordId)
                && credDecoded.exportRecordRev == 3);
        SyncCore.Snapshot emptySnap = snap(item("x", "X", 1, 100));
        SyncCore.MergeResult credMerge = SyncCore.merge(
                emptySnap, credDecoded);
        check("sync adopts credential selection",
                "cred1".equals(credMerge.exportRecordId)
                && ExportRecord.isHiddenCredential(
                        find(credMerge.items, "cred1")));
        SyncCore.MergeResult credMerge2 = SyncCore.merge(
                credDecoded, emptySnap);
        check("sync selection converge both ways",
                credMerge.exportRecordId.equals(
                        credMerge2.exportRecordId));
        // 凭证被删后选中失效清除
        Vault.Item credDead = item("cred1",
                ExportRecord.CREDENTIAL_TITLE, 9, 900);
        credDead.user = ExportRecord.CREDENTIAL_USER;
        credDead.systemCredential = true;
        credDead.deleted = true;
        SyncCore.Snapshot deadSnap = snap(credDead);
        deadSnap.exportRecordId = "cred1";
        deadSnap.exportRecordRev = 9;
        SyncCore.MergeResult deadMerge = SyncCore.merge(
                credDecoded, deadSnap);
        check("sync deleted credential clears selection",
                deadMerge.exportRecordId.isEmpty());

        // 头像文件名安全
        check("avatar name safe", SyncCore.isSafeAvatarName("a-1_2.jpg"));
        check("avatar traversal rejected",
                !SyncCore.isSafeAvatarName("../evil.jpg"));
        check("avatar slash rejected", !SyncCore.isSafeAvatarName("a/b.jpg"));
        check("avatar ext rejected", !SyncCore.isSafeAvatarName("a.png"));

        // touch 语义
        Vault.Item touched = item("a", "A", 1, 0);
        SyncCore.touchNew(touched, "dev1", 1000);
        check("touchNew keeps rev1", touched.rev == 1 && touched.updatedAt == 1000
                && touched.origin.equals("dev1"));
        SyncCore.touch(touched, "dev1", 2000);
        check("touch bumps rev", touched.rev == 2 && touched.updatedAt == 2000);
    }

    static void cryptoTests() throws Exception {
        // HKDF RFC 5869 测试向量 1
        byte[] ikm = new byte[22];
        Arrays.fill(ikm, (byte) 0x0b);
        byte[] salt = hex("000102030405060708090a0b0c");
        byte[] info = hex("f0f1f2f3f4f5f6f7f8f9");
        byte[] okm = SyncCrypto.hkdf(ikm, salt, info, 42);
        checkEq("hkdf rfc5869 vector", SyncCore.sha256Hex(okm),
                SyncCore.sha256Hex(hex("3cb25f25faacd57a90434f64d0362f2a"
                        + "2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865")));

        // ECDH 双端派生一致 + 确认码一致
        KeyPair host = SyncCrypto.newKeyPair();
        KeyPair guest = SyncCrypto.newKeyPair();
        byte[] hostPub = SyncCrypto.publicKeyBytes(host);
        byte[] guestPub = SyncCrypto.publicKeyBytes(guest);
        byte[] oneTime = new byte[32];
        Arrays.fill(oneTime, (byte) 7);
        SyncCrypto.SessionKeys hostKeys = SyncCrypto.deriveKeys(
                host, guestPub, oneTime, hostPub, guestPub);
        SyncCrypto.SessionKeys guestKeys = SyncCrypto.deriveKeys(
                guest, hostPub, oneTime, hostPub, guestPub);
        check("ecdh host->guest key match",
                Arrays.equals(hostKeys.hostToGuest, guestKeys.hostToGuest));
        check("ecdh guest->host key match",
                Arrays.equals(hostKeys.guestToHost, guestKeys.guestToHost));
        check("directional keys differ",
                !Arrays.equals(hostKeys.hostToGuest, hostKeys.guestToHost));
        String code1 = SyncCrypto.confirmCode(hostPub, guestPub, oneTime);
        String code2 = SyncCrypto.confirmCode(hostPub, guestPub, oneTime);
        check("confirm code 6 digits", code1.matches("[0-9]{6}"));
        checkEq("confirm code both sides", code1, code2);

        // 帧往返 + 篡改必失败 + 乱序必失败
        SyncCrypto.FrameCipher sender =
                new SyncCrypto.FrameCipher(hostKeys.hostToGuest, 0);
        SyncCrypto.FrameCipher receiver =
                new SyncCrypto.FrameCipher(guestKeys.hostToGuest, 0);
        byte[] frame1 = sender.encrypt(4, "hello".getBytes(StandardCharsets.UTF_8));
        byte[] frame2 = sender.encrypt(4, "world".getBytes(StandardCharsets.UTF_8));
        SyncCrypto.Frame got1 = receiver.decrypt(frame1);
        checkEq("frame roundtrip", new String(got1.payload, StandardCharsets.UTF_8),
                "hello");
        byte[] tampered = frame2.clone();
        tampered[tampered.length - 1] ^= 1;
        boolean tamperFailed = false;
        try { receiver.decrypt(tampered); } catch (Exception e) { tamperFailed = true; }
        check("tampered frame rejected", tamperFailed);
        SyncCrypto.FrameCipher receiver2 =
                new SyncCrypto.FrameCipher(guestKeys.hostToGuest, 0);
        boolean reorderFailed = false;
        try { receiver2.decrypt(frame2); } catch (Exception e) { reorderFailed = true; }
        check("out-of-order frame rejected", reorderFailed);
        boolean replayFailed = false;
        try { receiver.decrypt(frame1); } catch (Exception e) { replayFailed = true; }
        check("replayed frame rejected", replayFailed);

        // QR 编解码 + 私网校验
        SyncCrypto.QrData qr = new SyncCrypto.QrData();
        qr.version = SyncCrypto.PROTOCOL_VERSION;
        qr.expiresAt = System.currentTimeMillis() + 120000;
        qr.port = 54321;
        qr.ips.add("192.168.1.20");
        qr.ips.add("10.0.0.5");
        qr.oneTimeKey = oneTime;
        qr.hostPublicKey = hostPub;
        SyncCrypto.QrData parsed = SyncCrypto.parseQr(SyncCrypto.encodeQr(qr));
        checkEq("qr port roundtrip", parsed.port, 54321);
        checkEq("qr ips roundtrip", parsed.ips.size(), 2);
        check("qr key roundtrip", Arrays.equals(parsed.oneTimeKey, oneTime));
        boolean badQr = false;
        try { SyncCrypto.parseQr("otpauth://totp/x"); }
        catch (Exception e) { badQr = true; }
        check("non-sync qr rejected", badQr);
        check("private 192.168", SyncCrypto.isPrivateOrLinkLocal("192.168.1.2"));
        check("private 10", SyncCrypto.isPrivateOrLinkLocal("10.1.2.3"));
        check("private 172.16", SyncCrypto.isPrivateOrLinkLocal("172.16.0.9"));
        check("linklocal 169.254", SyncCrypto.isPrivateOrLinkLocal("169.254.1.1"));
        check("public rejected", !SyncCrypto.isPrivateOrLinkLocal("8.8.8.8"));
        check("public 172.32 rejected", !SyncCrypto.isPrivateOrLinkLocal("172.32.0.1"));
        check("loopback not private", !SyncCrypto.isPrivateOrLinkLocal("127.0.0.1"));

        // gzip 往返
        byte[] raw = "keyo sync snapshot".getBytes(StandardCharsets.UTF_8);
        check("gzip roundtrip",
                Arrays.equals(SyncCrypto.gunzip(SyncCrypto.gzip(raw)), raw));
    }

    static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    // ---------- loopback 双端 ----------
    static class MemoryData implements SyncEngine.LocalData {
        SyncCore.Snapshot current;
        final Map<String, byte[]> avatarStore = new HashMap<>();
        MemoryData(SyncCore.Snapshot initial) { current = initial; }
        public synchronized SyncCore.Snapshot snapshot() {
            SyncCore.Snapshot s = SyncCore.cloneSnapshot(current);
            for (Vault.Item i : s.items)
                if (i.avatar != null && avatarStore.containsKey(i.avatar))
                    s.avatars.put(i.avatar, avatarStore.get(i.avatar).clone());
            return s;
        }
        public synchronized void apply(SyncCore.MergeResult merged,
                                       SyncCore.Snapshot localUsed,
                                       SyncCore.Snapshot remote) {
            SyncCore.Snapshot next = new SyncCore.Snapshot();
            for (Vault.Item i : merged.items) next.items.add(SyncCore.cloneItem(i));
            for (Vault.Folder f : merged.folders)
                next.folders.add(SyncCore.cloneFolder(f));
            current = next;
            for (Map.Entry<String, byte[]> e : remote.avatars.entrySet())
                if (!avatarStore.containsKey(e.getKey()))
                    avatarStore.put(e.getKey(), e.getValue().clone());
        }
    }

    static class TestListener implements SyncEngine.Listener {
        final CountDownLatch qrLatch = new CountDownLatch(1);
        final CountDownLatch doneLatch = new CountDownLatch(1);
        final AtomicReference<String> qr = new AtomicReference<>();
        final AtomicReference<String> confirmCode = new AtomicReference<>();
        final AtomicReference<SyncCore.MergeResult> result = new AtomicReference<>();
        final AtomicReference<String> error = new AtomicReference<>();
        volatile boolean confirmDecision = true;
        volatile long confirmDelayMs = 0;
        public void onQrReady(String payload, long expiresAt) {
            qr.set(payload);
            qrLatch.countDown();
        }
        public void onState(String state) { }
        public boolean awaitConfirm(String code) {
            confirmCode.set(code);
            if (confirmDelayMs > 0) {
                try { Thread.sleep(confirmDelayMs); }
                catch (InterruptedException ignored) { }
            }
            return confirmDecision;
        }
        public void onComplete(SyncCore.MergeResult r) {
            result.set(r);
            doneLatch.countDown();
        }
        public void onError(String code, String detail) {
            error.set(code + ": " + detail);
            doneLatch.countDown();
        }
    }

    static void loopbackTests() throws Exception {
        // 完整一轮：A 有 google 密码+头像，B 有验证器+文件夹，同步后两边一致
        SyncCore.Snapshot aSnap = snap(item("a", "Google", 1, 100));
        aSnap.items.get(0).avatar = "a-1.jpg";
        MemoryData aData = new MemoryData(aSnap);
        aData.avatarStore.put("a-1.jpg", new byte[]{9, 8, 7});
        SyncCore.Snapshot bSnap = new SyncCore.Snapshot();
        Vault.Item totp = item("t", "Google:me@example.com", 1, 100);
        totp.type = "totp"; totp.totp = "JBSWY3DPEHPK3PXP";
        totp.folderId = "f1";
        bSnap.items.add(totp);
        bSnap.folders.add(folder("f1", "google", 1, 100));
        MemoryData bData = new MemoryData(bSnap);

        TestListener hostListener = new TestListener();
        TestListener guestListener = new TestListener();
        SyncEngine host = new SyncEngine(hostListener, aData);
        host.allowLoopbackForTest = true;
        Thread hostThread = new Thread(host::runHost);
        hostThread.start();
        check("host qr ready", hostListener.qrLatch.await(5, TimeUnit.SECONDS));
        SyncEngine guest = new SyncEngine(guestListener, bData);
        guest.allowLoopbackForTest = true;
        Thread guestThread = new Thread(() -> guest.runGuest(hostListener.qr.get()));
        guestThread.start();
        boolean hostDone = hostListener.doneLatch.await(15, TimeUnit.SECONDS);
        boolean guestDone = guestListener.doneLatch.await(15, TimeUnit.SECONDS);
        hostThread.join(5000);
        guestThread.join(5000);
        check("loopback host completes", hostDone
                && hostListener.result.get() != null);
        check("loopback guest completes", guestDone
                && guestListener.result.get() != null);
        if (hostListener.error.get() != null)
            System.out.println("  host error: " + hostListener.error.get());
        if (guestListener.error.get() != null)
            System.out.println("  guest error: " + guestListener.error.get());
        checkEq("loopback confirm codes match",
                hostListener.confirmCode.get(), guestListener.confirmCode.get());
        checkEq("loopback A gained totp", visibleCount(aData.current.items), 2);
        checkEq("loopback B gained password", visibleCount(bData.current.items), 2);
        checkEq("loopback A gained folder", aData.current.folders.size(), 1);
        check("loopback avatar transferred",
                bData.avatarStore.containsKey("a-1.jpg"));
        checkEq("loopback merged hash equal",
                SyncCore.recordsHash(aData.current.items, aData.current.folders),
                SyncCore.recordsHash(bData.current.items, bData.current.folders));
        checkEq("loopback host added count",
                hostListener.result.get() == null ? -1
                        : hostListener.result.get().added, 2);

        // 第二轮幂等：删一条再同步不复活
        Vault.Item toDelete = find(aData.current.items, "a");
        toDelete.deleted = true;
        SyncCore.touch(toDelete, "devA", System.currentTimeMillis());
        TestListener host2Listener = new TestListener();
        TestListener guest2Listener = new TestListener();
        SyncEngine host2 = new SyncEngine(host2Listener, aData);
        host2.allowLoopbackForTest = true;
        Thread host2Thread = new Thread(host2::runHost);
        host2Thread.start();
        host2Listener.qrLatch.await(5, TimeUnit.SECONDS);
        SyncEngine guest2 = new SyncEngine(guest2Listener, bData);
        guest2.allowLoopbackForTest = true;
        Thread guest2Thread = new Thread(
                () -> guest2.runGuest(host2Listener.qr.get()));
        guest2Thread.start();
        host2Listener.doneLatch.await(15, TimeUnit.SECONDS);
        guest2Listener.doneLatch.await(15, TimeUnit.SECONDS);
        host2Thread.join(5000);
        guest2Thread.join(5000);
        check("second sync delete propagates",
                find(bData.current.items, "a").deleted);
        checkEq("second sync visible count", visibleCount(bData.current.items), 1);

        // 客机取消确认：主机收到 peer_cancel，数据不变
        MemoryData cData = new MemoryData(snap(item("c", "C", 1, 100)));
        MemoryData dData = new MemoryData(snap(item("d", "D", 1, 100)));
        TestListener host3Listener = new TestListener();
        TestListener guest3Listener = new TestListener();
        guest3Listener.confirmDecision = false;
        SyncEngine host3 = new SyncEngine(host3Listener, cData);
        host3.allowLoopbackForTest = true;
        Thread host3Thread = new Thread(host3::runHost);
        host3Thread.start();
        host3Listener.qrLatch.await(5, TimeUnit.SECONDS);
        SyncEngine guest3 = new SyncEngine(guest3Listener, dData);
        guest3.allowLoopbackForTest = true;
        Thread guest3Thread = new Thread(
                () -> guest3.runGuest(host3Listener.qr.get()));
        guest3Thread.start();
        host3Listener.doneLatch.await(15, TimeUnit.SECONDS);
        guest3Listener.doneLatch.await(15, TimeUnit.SECONDS);
        host3Thread.join(5000);
        guest3Thread.join(5000);
        check("guest cancel host sees peer_cancel",
                host3Listener.error.get() != null
                        && host3Listener.error.get().startsWith(
                                SyncEngine.ERR_PEER_CANCEL));
        checkEq("cancel leaves host data unchanged",
                visibleCount(cData.current.items), 1);
        checkEq("cancel leaves guest data unchanged",
                visibleCount(dData.current.items), 1);

        // 主机等待超时（配对码过期）
        TestListener host4Listener = new TestListener();
        SyncEngine host4 = new SyncEngine(host4Listener,
                new MemoryData(snap(item("e", "E", 1, 100))));
        host4.allowLoopbackForTest = true;
        host4.acceptTimeoutMs = 600;
        long start = System.currentTimeMillis();
        host4.runHost();
        check("host accept timeout expired",
                host4Listener.error.get() != null
                        && host4Listener.error.get().startsWith(
                                SyncEngine.ERR_EXPIRED)
                        && System.currentTimeMillis() - start < 5000);

        // 过期配对码客机直接拒绝
        SyncCrypto.QrData expired = new SyncCrypto.QrData();
        expired.version = SyncCrypto.PROTOCOL_VERSION;
        expired.expiresAt = System.currentTimeMillis() - 1000;
        expired.port = 12345;
        expired.ips.add("192.168.1.2");
        expired.oneTimeKey = new byte[32];
        expired.hostPublicKey = new byte[91];
        TestListener guest5Listener = new TestListener();
        SyncEngine guest5 = new SyncEngine(guest5Listener,
                new MemoryData(snap()));
        guest5.runGuest(SyncCrypto.encodeQr(expired));
        check("expired qr rejected",
                guest5Listener.error.get() != null
                        && guest5Listener.error.get().startsWith(
                                SyncEngine.ERR_EXPIRED));

        // 公网 IP 配对码拒绝
        SyncCrypto.QrData pub = new SyncCrypto.QrData();
        pub.version = SyncCrypto.PROTOCOL_VERSION;
        pub.expiresAt = System.currentTimeMillis() + 60000;
        pub.port = 12345;
        pub.ips.add("8.8.8.8");
        pub.oneTimeKey = new byte[32];
        pub.hostPublicKey = new byte[91];
        TestListener guest6Listener = new TestListener();
        SyncEngine guest6 = new SyncEngine(guest6Listener,
                new MemoryData(snap()));
        guest6.runGuest(SyncCrypto.encodeQr(pub));
        check("public ip qr rejected",
                guest6Listener.error.get() != null
                        && guest6Listener.error.get().startsWith(
                                SyncEngine.ERR_NOT_PRIVATE));
    }

    public static void main(String[] args) throws Exception {
        mergeTests();
        cryptoTests();
        loopbackTests();
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
