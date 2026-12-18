# 扩展桥接协议

桌面应用保管保险库。浏览器扩展通过 Native Messaging 或本机回环 HTTP 查询解锁状态和凭据。完整字段见 [`ipc/native-messaging-protocol.json`](../ipc/native-messaging-protocol.json)。

宿主名称：`com.mmsuo.intranetpass`

## 传输

1. **Native Messaging（首次握手 / 回退）**  
   浏览器拉起**同一桌面应用**入口：Windows 为 `IntranetPasswordAutofill.exe`（识别扩展 origin 后进入 stdio 模式）；Linux / macOS 为 `intranetpass-nmh` 短跳板，再 `exec` 桌面程序 `--native-messaging`。开发环境是 `desktopApp/build/native-host/intranetpass-nmh`（同样调用 `MainKt --native-messaging`）。帧格式：4 字节小端长度 + UTF-8 JSON。该进程把请求转到已在运行的桌面回环接口。扩展 background 使用 `connectNative` **长连接**复用同一宿主进程；`ping` / `getStatus` 成功响应会附带 `loopbackHost` / `loopbackPort` / `loopbackToken` / `loopbackRpcPath`，供后续热路径使用。

2. **Loopback（扩展热路径，优先）**  
   桌面应用启动后监听 `127.0.0.1:<临时端口>`，路径 `POST /v1/rpc`。扩展在拿到 pairing 后直接 `fetch` 回环，避免每次填充冷启动 JVM。配对信息同时写在数据目录的 `bridge.json`（供 NM 子进程转发）：

   - Windows: `%APPDATA%\IntranetPasswordAutofill\bridge.json`
   - macOS: `~/Library/Application Support/IntranetPasswordAutofill/bridge.json`
   - Linux: `~/.local/share/intranet-password-autofill/bridge.json`

   请求头使用 `X-IntranetPass-Token: <token>` 或 `Authorization: Bearer <token>`。应用退出后删除该文件。

桌面应用必须处于运行状态。保险库锁定时，`lookupCredentials` / `addCredential` / `updateCredential` / `deleteCredential` 返回 `LOCKED`，不含密码。

## 请求

```json
{"type":"ping","requestId":"1"}
{"type":"getStatus","requestId":"2"}
{"type":"lookupCredentials","requestId":"4","host":"portal.intranet.local"}
{"type":"addCredential","requestId":"5","host":"https://portal.intranet.local:8443/login","title":"门户","username":"alice","password":"s3cret"}
{"type":"updateCredential","requestId":"6","id":"cred-1","host":"portal.intranet.local","title":"门户","username":"alice","password":"new-s3cret"}
{"type":"deleteCredential","requestId":"7","id":"cred-1"}
```

`host` 可以是 `location.host` 或完整 URL。规范化后与凭据站点做精确匹配，端口会被去掉（与桌面 `HostMatcher.normalize` 一致）。`*.example.local` 这类通配符无效。子域不会命中父域凭据。

## 响应要点

- `ping` / `getStatus`：`unlocked`、`appRunning`
- `lookupCredentials`：仅在已解锁时返回 `credentials`（含 `username` 与 `password`）。只包含规范化 host 与当前页精确匹配的条目；无匹配时 `allowed=true` 且凭据数组为空。无法规范化的 host 返回 `allowed=false`
- `addCredential` / `updateCredential`：已解锁时写入保险库，返回 `credentialSaved`（含规范化后的 `credential`）；锁定返回 `LOCKED`（无明文）
- `deleteCredential`：已解锁时删除，返回 `credentialDeleted`；缺失 id 返回 `NOT_FOUND`；锁定返回 `LOCKED`
- 错误码：`INVALID_REQUEST`、`INVALID_HOST`、`LOCKED`、`NOT_FOUND`、`APP_UNAVAILABLE`、`UNAUTHORIZED`、`INTERNAL`

## 注册 Native Messaging 宿主

桌面应用每次启动会自动把当前用户清单指向**桌面应用本身**（Windows）或同目录短跳板（Linux / macOS）；应用内 **扩展** 页、安装目录脚本和 `--register-native-host` 可作为备用。完整步骤见 [`install.md`](install.md)。

开发环境先生成 Gradle 跳板（调用同一 `MainKt` + `--native-messaging`）：

```bash
./gradlew :desktopApp:prepareNativeHost
```

Linux / macOS（当前用户）：

```bash
./scripts/register-native-host.sh
```

Windows：

```bat
gradlew.bat :desktopApp:prepareNativeHost
powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
```

脚本会依次查找 `NATIVE_HOST_PATH` / `INTRANETPASS_NATIVE_HOST`、安装目录中的桌面程序（或 Unix 跳板）、以及开发用的 `desktopApp/build/native-host`。清单写在应用数据目录的 `native-messaging/` 下。

默认允许的扩展 ID：

- Chrome / Edge 未打包扩展：`gnknchkoacddibpoppnalfhlbnlbhaon`（来自 `extensions/chromium/manifest.json` 的 `key`，与 `extension-stub/` 相同）
- Firefox：`intranetpass@mmsuo`

若浏览器显示了不同 ID，设置 `CHROME_EXTENSION_ID` / `FIREFOX_EXTENSION_ID` 再重新注册。

Chrome / Edge 查找位置：

| 系统 | 位置 |
| --- | --- |
| Windows | `HKCU\Software\Google\Chrome\NativeMessagingHosts\com.mmsuo.intranetpass` 与 `HKCU\Software\Microsoft\Edge\NativeMessagingHosts\com.mmsuo.intranetpass`，默认值为清单路径 |
| macOS | `~/Library/Application Support/Google/Chrome/NativeMessagingHosts/`、`.../Microsoft Edge/NativeMessagingHosts/` |
| Linux | `~/.config/google-chrome/NativeMessagingHosts/`、`~/.config/microsoft-edge/NativeMessagingHosts/`、`~/.config/chromium/NativeMessagingHosts/` |

Firefox：

| 系统 | 位置 |
| --- | --- |
| Windows | `HKCU\Software\Mozilla\NativeMessagingHosts\com.mmsuo.intranetpass` |
| macOS | `~/Library/Application Support/Mozilla/NativeMessagingHosts/` |
| Linux | `~/.mozilla/native-messaging-hosts/` |

清单里的 `path` 必须是绝对路径，指向桌面程序（Windows）或 `--native-messaging` 短跳板（Linux / macOS）。

## 扩展

正式填充扩展：

- Chrome / Edge：加载 `extensions/chromium/`
- Firefox：加载 `extensions/firefox/manifest.json`

二者在工具栏点击或登录框旁图标点击后调用 `getStatus`、`lookupCredentials`，并可 `addCredential` / `updateCredential` / `deleteCredential`（框旁经 background 代理 Native Messaging）。加载步骤见 [`browser-extensions.md`](browser-extensions.md)。

`extension-stub/` 仍只演示 `sendNativeMessage` ping，不含填充逻辑。
