# 扩展桥接协议

桌面应用保管保险库。浏览器扩展通过 Native Messaging 或本机回环 HTTP 查询解锁状态、白名单和凭据。完整字段见 [`ipc/native-messaging-protocol.json`](../ipc/native-messaging-protocol.json)。

宿主名称：`com.mmsuo.intranetpass`

## 传输

1. **Native Messaging（优先）**  
   浏览器拉起已注册的宿主。安装包中是 `bin/intranetpass-nmh`（Windows 为应用目录下的 `intranetpass-nmh.bat`），使用自带运行时。开发环境才是 `desktopApp/build/native-host/intranetpass-nmh`。帧格式：4 字节小端长度 + UTF-8 JSON。宿主进程把请求转到已启动桌面应用的回环接口。

2. **Loopback 回退**  
   桌面应用启动后监听 `127.0.0.1:<临时端口>`，路径 `POST /v1/rpc`。配对信息写在数据目录的 `bridge.json`：

   - Windows: `%APPDATA%\IntranetPasswordAutofill\bridge.json`
   - macOS: `~/Library/Application Support/IntranetPasswordAutofill/bridge.json`
   - Linux: `~/.local/share/intranet-password-autofill/bridge.json`

   请求头使用 `X-IntranetPass-Token: <token>` 或 `Authorization: Bearer <token>`。应用退出后删除该文件。

桌面应用必须处于运行状态。保险库锁定时，`lookupCredentials` 返回 `LOCKED`，不含密码。

## 请求

```json
{"type":"ping","requestId":"1"}
{"type":"getStatus","requestId":"2"}
{"type":"checkWhitelist","requestId":"3","host":"portal.intranet.local"}
{"type":"lookupCredentials","requestId":"4","host":"portal.intranet.local"}
```

`host` 可以是 `location.host` 或完整 URL。规范化后做精确匹配，端口会被去掉。`*.example.local` 这类通配符无效。子域不会命中父域白名单。

## 响应要点

- `ping` / `getStatus`：`unlocked`、`appRunning`
- `checkWhitelist`：`allowed`；锁定时 `unlocked=false` 且 `allowed=false`
- `lookupCredentials`：仅在已解锁且 host 在白名单时返回 `credentials`（含 `username` 与 `password`）。非白名单返回 `allowed=false` 和空数组
- 错误码：`INVALID_REQUEST`、`INVALID_HOST`、`LOCKED`、`APP_UNAVAILABLE`、`UNAUTHORIZED`、`INTERNAL`

## 注册 Native Messaging 宿主

安装包、应用内 **扩展** 页和 `--register-native-host` 都会把当前用户清单指向打包后的宿主。完整步骤见 [`install.md`](install.md)。

开发环境先生成 Gradle 包装脚本：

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

脚本会依次查找 `NATIVE_HOST_PATH`、安装目录中的打包宿主、`/opt/intranetpasswordautofill`，以及开发用的 `desktopApp/build/native-host`。清单写在应用数据目录的 `native-messaging/` 下，避免指向随后被清理的构建产物。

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

清单里的 `path` 必须指向可执行包装脚本。Linux / macOS 要求绝对路径。

## 扩展

正式填充扩展：

- Chrome / Edge：加载 `extensions/chromium/`
- Firefox：加载 `extensions/firefox/manifest.json`

二者都只在工具栏点击后调用 `getStatus`、`checkWhitelist`、`lookupCredentials`。加载步骤见 [`browser-extensions.md`](browser-extensions.md)。

`extension-stub/` 仍只演示 `sendNativeMessage` ping，不含填充逻辑。
