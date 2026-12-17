# 浏览器扩展（Chrome / Edge / Firefox）

扩展是薄客户端：用户点击工具栏图标后，才向本机桌面应用查询解锁状态、白名单和当前 host 的凭据，然后只填充用户名和密码框。页面加载时不会注入脚本，也不会自动填充。

宿主名、请求字段和错误码仍以 [`ipc-bridge.md`](ipc-bridge.md) 与 [`../ipc/native-messaging-protocol.json`](../ipc/native-messaging-protocol.json) 为准。扩展通过 Native Messaging 宿主 `com.mmsuo.intranetpass` 访问桌面回环桥接，不把密码发到外网。

## 目录

| 路径 | 浏览器 |
| --- | --- |
| `extensions/chromium/` | Chrome 与 Edge（Manifest V3） |
| `extensions/firefox/` | Firefox 临时加载 / 附加组件 |
| `extension-stub/` | 仅 ping 宿主，不含填充 |

未打包 ID 与上一阶段 stub 相同，默认注册脚本不用改：

- Chrome / Edge：`gnknchkoacddibpoppnalfhlbnlbhaon`（来自 Chromium 清单里的 `key`）
- Firefox：`intranetpass@mmsuo`

若 Edge 或 Chrome 显示了不同 ID，设置 `CHROME_EXTENSION_ID` 后重新运行注册脚本。

## 先注册 Native Messaging 宿主

桌面应用必须处于运行且已解锁状态。安装用户按 [`install.md`](install.md) 注册打包宿主：应用 **扩展** 页、安装目录脚本，或 `--register-native-host`。

从源码开发时：

```bash
./gradlew :desktopApp:prepareNativeHost
./scripts/register-native-host.sh
```

Windows：

```bat
gradlew.bat :desktopApp:prepareNativeHost
powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
```

然后启动桌面应用：

```bash
./gradlew :desktopApp:run
```

## 在 Edge 中加载未打包扩展

1. 打开 `edge://extensions`。
2. 打开左下角 **开发人员模式**。
3. 点击 **加载解压缩的扩展**。
4. 选择 `extensions/chromium` 目录（含 `manifest.json` 的那一层）。安装包内也有这份目录。
5. 把扩展固定到工具栏。打开 `edge://extensions` 可查看扩展 ID，应与 `gnknchkoacddibpoppnalfhlbnlbhaon` 一致。
6. 先启动并解锁桌面应用，再打开白名单内网登录页，点击扩展图标。

企业策略若禁用开发人员模式或未打包扩展，需要管理员允许后才能加载。

默认用户配置下，Edge 从上面的 Native Messaging 注册目录读取宿主清单。若用自定义 `--user-data-dir` 做开发验证，还要把同一份宿主清单放到该目录的 `NativeMessagingHosts` 中，否则扩展会提示找不到宿主。

## 在 Chrome 中加载未打包扩展

1. 打开 `chrome://extensions`。
2. 打开 **开发者模式**。
3. 点击 **加载已解压的扩展程序**，选择 `extensions/chromium`。
4. 固定到工具栏后，在登录页点击图标。

## 在 Firefox 中临时加载

1. 打开 `about:debugging#/runtime/this-firefox`。
2. 点击 **临时载入附加组件**。
3. 选择 `extensions/firefox/manifest.json`。
4. 确认附加组件 ID 为 `intranetpass@mmsuo`。
5. 在登录页点击工具栏图标。

临时加载在 Firefox 重启后会消失，需要重新载入。

## 点击后的行为

1. 读取当前标签页 `location.host`（仅 `http` / `https`）。
2. `getStatus`：桌面未运行或保险库锁定时给出说明，不填充。
3. `checkWhitelist`：非白名单 host 给出说明，不填充。
4. `lookupCredentials`：取回该 host 的用户名和密码。
5. 仅一条凭据时立即填入检测到的用户名框和密码框；多条时先在弹出页选择账号。

字段检测：可见的 `input[type=password]`，再按 `autocomplete`、`type=email`、name/id/label 中的用户名线索，以及密码框前方最近的文本框，寻找用户名框。不提交表单，不填验证码、一次性密码或其他字段。

锁定、未运行、非白名单、无凭据、找不到密码框时，弹出页会显示原因，页面字段保持原样。
