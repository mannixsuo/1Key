# 浏览器扩展（Chrome / Edge / Firefox）

扩展是薄客户端：在登录框旁显示小图标，或通过工具栏弹出页，在用户点击后才向本机桌面应用查询解锁状态与当前 host 的凭据，然后只填充用户名和密码框。页面加载时不会自动填入密钥。

宿主名、请求字段和错误码仍以 [`ipc-bridge.md`](ipc-bridge.md) 与 [`../ipc/native-messaging-protocol.json`](../ipc/native-messaging-protocol.json) 为准。扩展 background 经 Native Messaging 宿主 `com.mmsuo.intranetpass` 做首次握手后，优先走本机回环 HTTP（避免每次填充冷启 JVM），不把密码发到外网。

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

## 先启动桌面应用（自动注册）

桌面应用必须处于运行且已解锁状态。Native Messaging 与桌面应用是同一入口：启动应用即会自动为当前用户注册；失败时可用 **扩展** 页或 `--register-native-host`（见 [`install.md`](install.md)）。不必单独启动任何宿主进程。

从源码开发时：

```bash
./gradlew :desktopApp:prepareNativeHost
./scripts/register-native-host.sh
./gradlew :desktopApp:run
```

Windows：

```bat
gradlew.bat :desktopApp:prepareNativeHost
powershell -ExecutionPolicy Bypass -File .\scripts\register-native-host.ps1
gradlew.bat :desktopApp:run
```

## 在 Edge 中加载未打包扩展

1. 打开 `edge://extensions`。
2. 打开左下角 **开发人员模式**。
3. 点击 **加载解压缩的扩展**。
4. 选择 `extensions/chromium` 目录（含 `manifest.json` 的那一层）。安装包内也有这份目录。
5. 把扩展固定到工具栏。打开 `edge://extensions` 可查看扩展 ID，应与 `gnknchkoacddibpoppnalfhlbnlbhaon` 一致。
6. 先启动并解锁桌面应用，再打开已保存凭据的内网登录页：可点字段旁小图标，或点工具栏扩展图标。

企业策略若禁用开发人员模式或未打包扩展，需要管理员允许后才能加载。

默认用户配置下，Edge 从上面的 Native Messaging 注册目录读取宿主清单。若用自定义 `--user-data-dir` 做开发验证，还要把同一份宿主清单放到该目录的 `NativeMessagingHosts` 中，否则扩展会提示找不到宿主。

### 重新加载（改过扩展代码后）

1. 打开 `edge://extensions`。
2. 在「内网密码填充」卡片上点 **重新加载**。
3. **刷新** 已打开的登录页（内容脚本只在页面加载时注入；仅重载扩展不够）。
4. 若刚重新注册了 Native Messaging 宿主仍提示找不到宿主，**完全退出并重启 Edge**。

## 在 Chrome 中加载未打包扩展

1. 打开 `chrome://extensions`。
2. 打开 **开发者模式**。
3. 点击 **加载已解压的扩展程序**，选择 `extensions/chromium`。
4. 固定到工具栏后，在登录页点击字段旁图标或工具栏图标。
5. 代码变更后：扩展页 **重新加载**，再刷新登录页。

## 在 Firefox 中临时加载

1. 打开 `about:debugging#/runtime/this-firefox`。
2. 点击 **临时载入附加组件**。
3. 选择 `extensions/firefox/manifest.json`。
4. 确认附加组件 ID 为 `intranetpass@mmsuo`。
5. 在登录页点击字段旁图标或工具栏图标。

临时加载在 Firefox 重启后会消失，需要重新载入。

### 重新加载（改过扩展代码后）

1. 在 `about:debugging#/runtime/this-firefox` 找到该附加组件，点 **重新加载**。
2. **刷新** 已打开的登录页。
3. 若宿主仍不可用，重启 Firefox 并确认桌面应用已注册 `intranetpass@mmsuo`。

## 框旁图标与工具栏

两种入口共用同一套查询与填充逻辑：

1. **框旁图标**（内容脚本）：在可见的用户名/密码登录框**外侧右侧**显示小图标（不叠在输入框内，避免挡住站点的显示密码等控件）。点击后弹出浮动面板（中文），列出匹配账号；再点某一行，填充该组字段。每条账号下有「复制账号」「复制密码」「编辑」「删除」（删除需确认），并可「添加凭据」。SPA 晚出现的输入框由 `MutationObserver` 补标。
2. **工具栏弹出页**：查询匹配凭据后列出账号（仅一条时也会列出并可复制）；点账号行填充，或用「复制账号」「复制密码」；支持「添加凭据」与行内「编辑 / 删除」。

均不会在页面加载时自动填入密码；增删改也须用户点击触发。

## 点击后的行为

1. 读取当前页（或 iframe）`hostname`（仅 `http` / `https`，端口已剥离）。
2. `getStatus`：桌面未运行或保险库锁定时给出中文下一步说明，不返回密钥。
3. `lookupCredentials`：取回与该 host 精确匹配的用户名和密码。
4. 框旁面板列出账号（用户名预览）；工具栏在仅一条时直接填入。
5. 添加 / 编辑 / 删除经 `addCredential` / `updateCredential` / `deleteCredential` 写入桌面保险库；站点字段与桌面 `HostMatcher.normalize` 一致。锁定时返回 `LOCKED`，无明文。

字段检测：可见的 `input[type=password]`（排除确认/新密码），再按 `autocomplete`、`type=email`、name/id/label 中的用户名线索，以及密码框前方最近的文本框，寻找用户名框。填充使用原生 `value` setter，并派发 `input` / `change`（及 blur）事件，便于 SPA 识别。不提交表单，不填验证码、一次性密码或其他字段。

锁定、未运行、无匹配凭据、找不到密码框时，面板或弹出页会显示中文原因，页面字段保持原样。
