# Keyo

极简本地密码库 · A minimal local password vault for Android

Keyo 管理密码、验证码、卡片和通行密钥。数据只存本机：无账号、无服务器、无云同步、不上传。界面为 Material 3 Expressive 悬浮栏，纯 Java 手写 UI，无 Gradle 构建。

Keyo manages passwords, verification codes, cards, and passkeys. Everything stays on the device: no account, no server, no cloud sync, no uploads. The UI is a hand-written Material 3 Expressive floating bar in pure Java, built without Gradle.

## 功能 / Features

- **密码 / Passwords**：账号、手机号、密码、网址、多备注、分类文件夹、收藏、条目头像
- **验证器 / Authenticator**：TOTP 扫码、图片、粘贴 `otpauth://` 链接、手动添加、Google 迁移码、点链接直达导入
- **通行密钥 / Passkeys**：Android 14+ 系统 Credential Manager 提供方，私钥只存整库加密内
- **卡包 / Cards**：银行卡等卡片记录，扫码填充
- **生成器 / Generator**：密码学安全随机（`SecureRandom`），长度可滑可输
- **系统自动填充 / Autofill**：字段识别、域名与包名匹配、鉴权后填充、保存捕获
- **离线同步 / Offline sync**：同一 Wi-Fi 两台手机直连，扫码配对、双机核对确认码，不经服务器
- **导入导出 / Import & export**：CSV / Bitwarden JSON 明文与加密两种；导入重复自动合并（较新备份更新、旧备份不回滚）
- **导出加密 / Encrypted export**：开关默认关、手动开启；随机生成的隐藏凭证一证永证，导入自动解密
- **隐藏账号 / Hidden accounts**：卡片只剩名称，可正常截图，最近任务预览遮罩
- 动态色彩、深色、图标跟随动态壁纸、四语（中/英/日/韩）、跟随系统字体

## 安全模型 / Security model

- 整库单个加密文件：主密码经 **PBKDF2-HMAC-SHA256（310,000 次）** 派生 256 位密钥，**AES-256-GCM** 加密，不绑定设备密钥，换机凭主密码可恢复。
- 加密导出文件（`.keyo`）为 AES-128-GCM，凭证随机生成且锁定不可编辑；旧版 AES-256 容器导入仍兼容。
- 离线同步：临时 ECDH P-256 + 二维码一次性密钥，HKDF 派生会话密钥，AES-256-GCM 分帧传输，只连私网/链路本地地址。
- 通行密钥私钥只存在整库加密内，界面永不显示或复制。
- 明文 CSV/JSON 导出包含密码与通行密钥私钥，**等同密码**，请妥善保管，不要发给任何人。
- 恢复包 `Keyo-package.zip` 内含名为 `key` 的凭证文本，同样等同密码。

The whole vault is one encrypted file: the master password goes through **PBKDF2-HMAC-SHA256 (310,000 iterations)** to derive a 256-bit key, encrypted with **AES-256-GCM**, not bound to the device key. Encrypted exports (`.keyo`) use AES-128-GCM with a randomly generated, locked credential. Offline sync uses ephemeral ECDH P-256 plus a one-time QR secret, HKDF, and AES-256-GCM framing, private-network addresses only. Plaintext CSV/JSON exports contain passwords and passkey private keys — treat them as passwords.

## 联网说明 / Network use

Keyo 声明了 `INTERNET` 普通权限（打开应用不弹申请），只有两个用户主动触发的联网点：

1. 离线同步连接同一 Wi-Fi 的另一台手机（强制私网地址，路由器断外网也能传）。
2. 通行密钥登录原生 App 时，请求该网站的 `/.well-known/assetlinks.json` 做归属校验，不带库内数据。

没有广告、统计或崩溃上报 SDK。

Keyo declares the normal `INTERNET` permission for exactly two user-triggered cases: offline sync to another phone on the same Wi-Fi (private addresses only), and fetching a site's `assetlinks.json` to verify passkey ownership for native apps. No ads, analytics, or crash-reporting SDKs.

## 已知限制 / Known limitations

- 通行密钥创建/登录依赖系统 Credential Manager 与 OEM 实现；部分国行系统（如 HyperOS）可能把原生 App 的请求路由到自带密码管理器，Keyo 无法绕过系统拦截。
- 无云备份、WebDAV 或 KeePass kdbx 支持；备份靠导出文件与离线同步。
- 银行卡不支持 OCR。

Passkey creation/sign-in depends on the system Credential Manager and OEM behavior; some OEM builds route native-app requests to their built-in password manager, which Keyo cannot bypass. No cloud backup, WebDAV, or KeePass kdbx yet.

## 构建 / Build

需要 JDK 17+、Android SDK platform 34 与 build-tools 34.0.0、Python 3、curl 或 wget。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"   # 按你的 SDK 路径修改
bash build.sh
```

`build.sh` 会从 Maven Central / Google Maven 下载第三方依赖到 `libs/` 并校验 SHA-256，然后用 aapt2 / javac / d8 / apksigner 手工打包，产出 `passvault.apk`（本地 debug 签名）。正式发布请用自己的签名钥匙，**不要把签名钥匙提交到仓库**。

Requires JDK 17+, Android SDK platform 34 + build-tools 34.0.0, Python 3, and curl or wget. `build.sh` downloads pinned dependencies into `libs/` with SHA-256 verification and packages the APK manually (aapt2 / javac / d8 / apksigner) with a local debug signature. Use your own keystore for releases and never commit signing keys.

## 项目结构 / Layout

- `src/com/jamie/passvault/` — 全部源码（纯 Java，手写 UI）
- `res/`、`assets/` — 资源与特权浏览器名单
- `tests/` — 离线测试 harness
- `build.sh` — 手工构建脚本
- `stable-ids.txt` — 固化的资源 ID，避免版本间漂移

## 许可证 / License

[MIT](LICENSE) © 2026 Song Zhiyi（宋知意）

第三方库见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
