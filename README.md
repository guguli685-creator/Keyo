<div align="center">

<img src="docs/keyo-logo.svg" width="112" height="112" alt="Keyo 猫耳钥匙图标">

# Keyo

### 极简本地密码库

**密码、验证码、卡片、通行密钥——只存你的手机，不上云。**

作者 Su Wanqing

[![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white)](#构建)
[![Version](https://img.shields.io/badge/version-1.74-b83a5e?style=flat-square)](#下载)
[![Java](https://img.shields.io/badge/Java-pure%20Java-f89820?style=flat-square&logo=openjdk&logoColor=white)](#项目结构)
[![License](https://img.shields.io/badge/license-MIT-blue?style=flat-square)](LICENSE)
[![Local first](https://img.shields.io/badge/data-local%20only-2ea44f?style=flat-square)](#隐私与联网)

**简体中文** · [English](README.en.md)

[下载](#下载) · [功能](#功能) · [安全](#安全模型) · [隐私](#隐私与联网) · [构建](#构建)

</div>

---

## Keyo 是什么？

Keyo 是一款 Android 本地密码管理器。它没有账号系统，也没有服务器：所有数据都加密保存在手机里，换机靠导出备份或局域网离线同步。

| 你关心的事 | Keyo 的做法 |
| --- | --- |
| 数据存在哪里？ | 只存本机，整库加密成一个文件 |
| 要不要注册账号？ | 不用，没有账号系统 |
| 会不会上传服务器？ | 不会，没有服务器和云同步 |
| 换手机怎么办？ | 导出加密备份，或同一 Wi-Fi 离线同步 |
| 忘记主密码怎么办？ | 无法找回——这是本地加密的代价，请务必记牢并做好备份 |

## 下载

前往 [Releases](https://github.com/guguli685-creator/Keyo/releases) 下载最新 APK。

> [!NOTE]
> 当前 APK 使用本地 debug 签名发布，适合个人使用和测试。覆盖安装新版会保留数据；卸载会删除本机保险箱，卸载前请先导出备份。

## 功能

| 模块 | 能做什么 |
| --- | --- |
| 🔐 **密码** | 账号、手机号、密码、网址、多备注、分类文件夹、收藏、条目头像 |
| 🛡️ **验证器** | TOTP 扫码、相册识别、粘贴链接、手动添加、Google 迁移码、点链接直达导入 |
| 🔑 **通行密钥** | Android 14+ 系统 Credential Manager 提供方，私钥只存整库加密内 |
| 💳 **卡包** | 银行卡等卡片记录，支持扫码填充 |
| ✨ **生成器** | 密码学安全随机生成，长度可滑动也可双击输入 |
| ⌨️ **自动填充** | 系统自动填充，识别账号/密码/手机号字段，鉴权后填充 |
| 📶 **离线同步** | 同一 Wi-Fi 两台手机直连，扫码配对、双机核对确认码 |
| 📦 **导入导出** | CSV / Bitwarden JSON，加密与明文分开；导入重复自动合并 |
| 🙈 **隐藏账号** | 卡片只显示名称，可以放心截图，最近任务预览也会遮罩 |

界面是 Material 3 Expressive 悬浮栏，纯 Java 手写 UI。支持动态色彩、深色模式、图标跟随壁纸、中/英/日/韩四语和跟随系统字体。

## 安全模型

```mermaid
flowchart LR
    A["主密码"] --> B["PBKDF2-HMAC-SHA256<br/>310,000 次"]
    B --> C["256 位密钥"]
    C --> D["AES-256-GCM<br/>整库加密"]
    D --> E["手机内的<br/>单个保险箱文件"]
```

- **整库加密**：AES-256-GCM，不绑定设备密钥，换机凭主密码即可恢复。
- **加密导出**：`.keyo` 文件使用 AES-128-GCM，凭证随机生成且锁定不可编辑；开关默认关，必须手动开启。
- **一证永证**：隐藏凭证只在设置里管理，导入加密备份时自动解密，不出现在密码列表中。
- **离线同步**：临时 ECDH P-256 + 二维码一次性密钥，经 HKDF 派生会话密钥，AES-256-GCM 分帧传输，只连接私网地址。
- **通行密钥**：私钥只存在整库加密内，界面永不显示或复制。
- **随机生成**：密码、盐、IV 和凭证全部使用系统 `SecureRandom`。

> [!WARNING]
> 明文 CSV / JSON 导出包含密码和通行密钥私钥，**等同密码本身**。恢复包 `Keyo-package.zip` 里的 `key` 文件也一样。请妥善保管，不要发给任何人，也不要截图外传。

## 隐私与联网

Keyo 声明了 `INTERNET` 普通权限（打开应用不会弹申请），联网点只有以下三个：

| 场景 | 连到哪里 | 传什么 |
| --- | --- | --- |
| 离线同步 | 同一 Wi-Fi 的另一台手机 | 加密后的同步数据，不经服务器 |
| 通行密钥校验 | 目标网站的 `assetlinks.json` | 只读公开校验文件，不带库内数据 |
| 检查更新 | GitHub 最新 Release 信息 | 只读公开版本号，有新版自动推送提醒，不带库内数据 |

除此之外没有广告、统计、崩溃上报或任何第三方 SDK 在后台联网。

## 已知限制

- 通行密钥依赖系统 Credential Manager 和手机厂商实现。部分系统（例如国行 HyperOS）可能把原生 App 的请求交给自带密码管理器，Keyo 无法绕过系统拦截。
- 暂不支持云备份、WebDAV 和 KeePass `kdbx`。
- 银行卡暂不支持 OCR 识别。
- 主密码忘记后无法找回，也没有后门。

## 构建

需要：JDK 17+、Android SDK platform 34、build-tools 34.0.0、Python 3、curl 或 wget。

```bash
git clone https://github.com/guguli685-creator/Keyo.git
cd Keyo
export ANDROID_HOME="$HOME/Android/Sdk"  # 改成你的 SDK 路径
bash build.sh
```

`build.sh` 会自动完成这些事：

1. 从 Maven Central / Google Maven 下载固定版本的第三方依赖到 `libs/`，并校验 SHA-256。
2. 用 `aapt2`、`javac`、`d8` 手工打包，不依赖 Gradle。
3. 用本地 debug 签名产出 `passvault.apk`。

正式发布请换成自己的签名钥匙。**签名钥匙不要提交到仓库。**

## 项目结构

```text
Keyo/
├── src/com/jamie/passvault/   # 全部源码，纯 Java、手写 UI
├── res/                       # Android 资源
├── assets/                    # 通行密钥特权浏览器名单等
├── tests/                     # 离线测试 harness
├── docs/                      # README 图片等文档资源
├── build.sh                   # 手工构建脚本
└── stable-ids.txt             # 固化的资源 ID，避免版本间漂移
```

## English

Full English documentation: **[README.en.md](README.en.md)**

Keyo is a minimal, local-only password vault for Android. It manages passwords, TOTP codes, cards, and passkeys with no account, no server, and no cloud sync. The vault is a single AES-256-GCM encrypted file whose key is derived from your master password with PBKDF2-HMAC-SHA256 (310,000 iterations). It supports system autofill, Android 14+ passkey provider integration, offline same-Wi-Fi sync, encrypted/plain CSV and Bitwarden JSON import/export with duplicate merging, hidden-account mode, dynamic color, and four languages.

Download the APK from [Releases](https://github.com/guguli685-creator/Keyo/releases), or build it yourself with `bash build.sh` (JDK 17+, Android SDK 34).

## 许可证

[MIT](LICENSE) © 2026 Su Wanqing

第三方库及许可证见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
