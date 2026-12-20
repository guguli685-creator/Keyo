package com.jamie.passvault;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 导入重复：规范化认领、较新覆盖、旧备份不回滚、现有分组。 */
public class ImportDedupeHarness {
    static int pass, fail;
    static void ck(String name, boolean ok) {
        if (ok) pass++; else { fail++; System.out.println("FAIL " + name); }
    }
    static Vault.Item login(String title, String user, String url,
            String pass) {
        Vault.Item i = new Vault.Item();
        i.type = "login"; i.title = title; i.user = user;
        i.url = url; i.pass = pass;
        return i;
    }
    public static void main(String[] args) {
        Vault.Item google = login("Google", "User@Example.com",
                "https://www.accounts.google.com/login", "old");
        google.updatedAt = 1000;
        ImportDedupe.Index index = new ImportDedupe.Index();
        index.add(google, "");
        ck("host+user normalized",
                index.find(login("谷歌账号", " user@example.com ",
                        "http://accounts.google.com", "new"), "", "")
                        == google);
        ck("title+user when url differs",
                index.find(login(" Google ", "user@example.com",
                        "https://example.net", "new"), "", "") == google);
        ck("same email different service no merge",
                index.find(login("Meta", "user@example.com",
                        "https://meta.com", "new"), "", "") == null);
        Vault.Item phone = login("Bank", "", "https://bank.example", "x");
        phone.phone = "138 0013 8000";
        index.add(phone, "");
        Vault.Item phoneDup = login("银行", "",
                "https://www.bank.example/login", "y");
        phoneDup.phone = "13800138000";
        ck("host+phone normalized",
                index.find(phoneDup, "", "") == phone);
        Vault.Item bound = login("Mail", "a@example.com",
                "https://mail.example", "x");
        index.add(bound, "JBSWY3DPEHPK3PXP");
        Vault.Item embedded = login("邮箱", "a@example.com",
                "https://other.example", "y");
        embedded.totp = "otpauth://totp/Mail:a@example.com"
                + "?secret=JBSWY3DPEHPK3PXP&issuer=Mail";
        ck("bound secret claims embedded login",
                index.find(embedded, "", "") == bound);
        Vault.Item totp = new Vault.Item();
        totp.type = "totp"; totp.title = "未命名";
        totp.totp = "JBSWY3DPEHPK3PXP";
        index.add(totp, "");
        Vault.Item totpDup = new Vault.Item();
        totpDup.type = "totp"; totpDup.title = "Google";
        totpDup.user = "a@example.com";
        totpDup.totp = "otpauth://totp/Google:a@example.com"
                + "?secret=JBSWY3DPEHPK3PXP&issuer=Google&digits=8";
        ck("totp secret identity",
                index.find(totpDup, "", "") == totp);
        ck("totp duplicate merges identity+params",
                ImportDedupe.merge(totp, totpDup, false)
                        && "Google".equals(totp.title)
                        && "a@example.com".equals(totp.user)
                        && totp.totp.contains("digits=8"));
        Vault.Item card = new Vault.Item();
        card.type = "card"; card.title = "Visa";
        card.user = "4111 1111 1111 1111"; card.pass = "12/28";
        index.add(card, "");
        Vault.Item cardDup = new Vault.Item();
        cardDup.type = "card"; cardDup.title = "信用卡";
        cardDup.user = "4111111111111111"; cardDup.pass = "12/30";
        ck("card number normalized",
                index.find(cardDup, "", "") == card);
        Vault.Item newer = login("Google", "user@example.com",
                "https://accounts.google.com", "newpass");
        newer.phone = "13800138000";
        newer.notes.add("imported note");
        newer.fav = true;
        ck("newer import updates password+fill",
                ImportDedupe.merge(google, newer, true)
                        && "newpass".equals(google.pass)
                        && "13800138000".equals(google.phone)
                        && google.fav
                        && google.notes.contains("imported note"));
        Vault.Item older = login("Google", "user@example.com",
                "https://accounts.google.com", "oldpass");
        older.notes.add("old note");
        ck("older import does not rollback password",
                ImportDedupe.merge(google, older, false)
                        && "newpass".equals(google.pass)
                        && google.notes.contains("old note"));
        ck("same import idempotent",
                !ImportDedupe.merge(google, newer, true));
        Vault.Item a = login("A", "same@example.com",
                "https://a.example", "1");
        Vault.Item b = login("B", "same@example.com",
                "https://www.a.example/login", "2");
        Vault.Item c = login("C", "other@example.com",
                "https://c.example", "3");
        List<List<Vault.Item>> groups = ImportDedupe.duplicateGroups(
                Arrays.asList(a, b, c), new HashMap<String, String>());
        ck("existing duplicate group", groups.size() == 1
                && groups.get(0).size() == 2);
        Map<String, String> boundSecrets = new HashMap<>();
        Vault.Item d = login("D", "d@example.com",
                "https://d.example", "4");
        Vault.Item e = login("E", "d@example.com",
                "https://e.example", "5");
        e.totp = "JBSWY3DPEHPK3PXP";
        boundSecrets.put(d.id, "JBSWY3DPEHPK3PXP");
        ck("bound secret duplicate group",
                ImportDedupe.duplicateGroups(Arrays.asList(d, e),
                        boundSecrets).size() == 1);
        ck("updatedAt millis",
                ImportDedupe.parseUpdatedAt("1700000000000")
                        == 1700000000000L);
        ck("updatedAt seconds",
                ImportDedupe.parseUpdatedAt("1700000000")
                        == 1700000000000L);
        ck("updatedAt iso",
                ImportDedupe.parseUpdatedAt("2023-11-14T22:13:20Z")
                        == 1700000000000L);
        ck("updatedAt unknown zero",
                ImportDedupe.parseUpdatedAt("nope") == 0);
        System.out.println("ImportDedupeHarness " + pass + "/"
                + (pass + fail));
        if (fail > 0) System.exit(1);
    }
}
