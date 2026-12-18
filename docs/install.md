# 安装与日常使用

本文说明如何安装桌面应用、加载 Chrome / Edge / Firefox 扩展，以及在已保存凭据的站点上点击图标填充用户名和密码。Native Messaging 与桌面应用是**同一程序**：你只需启动桌面应用，不必再开第二个宿主进程。开发者从源码运行时步骤相同，只是应用来自 Gradle。

协议细节见 [`ipc-bridge.md`](ipc-bridge.md)。扩展行为见 [`browser-extensions.md`](browser-extensions.md)。

## 需要准备的东西

- 一台 Windows 或 Linux 电脑（macOS 安装包需在 Mac 上构建，见文末）。
- Edge、Chrome 或 Firefox 其中之一。内网主浏览器是 Edge。
- 安装包，或本仓库源码。安装包自带 Java 运行时，最终用户不必单独安装 JDK。
- 构建安装包需要 JDK 17 或更高（本仓库使用 JVM 17）以及 JDK 自带的 `jpackage`。Linux 打 `.deb` 还需要 `fakeroot`。

默认扩展 ID 未改：

- Chrome / Edge：`gnknchkoacddibpoppnalfhlbnlbhaon`
- Firefox：`intranetpass@mmsuo`

## 构建安装包

在仓库根目录执行。构建机必须与目标系统一致：Linux 打出 Linux 包，Windows 打出 Windows 包。

### Linux

```bash
./gradlew :desktopApp:packageInstallBundle
```

产物：

| 文件 | 路径 |
| --- | --- |
| Debian 安装包 | `desktopApp/build/compose/binaries/main/deb/intranetpasswordautofill_0.1.0_amd64.deb`（`packageInstallBundle` 会把注册脚本、扩展和本文重新打进 Deb） |
| 免安装压缩包 | `desktopApp/build/compose/binaries/main/zip/intranet-password-autofill-0.1.0-linux-<arch>.zip` |
| 已展开的应用目录 | `desktopApp/build/compose/binaries/main/app/IntranetPasswordAutofill/` |

压缩包和应用目录里已经包含：

- `bin/IntranetPasswordAutofill`：桌面应用（也是 Native Messaging 入口）
- `bin/intranetpass-nmh`：短跳板，仅供浏览器调用，内部 `exec` 同一桌面程序并带上 `--native-messaging`（Chromium 清单无法传 argv）
- `register-native-host.sh` / `unregister-native-host.sh`（备用）
- `extensions/chromium`、`extensions/firefox`
- `docs/install.md`

### Windows

在 Windows 上执行：

```bat
gradlew.bat :desktopApp:packageInstallBundle
```

产物：

| 文件 | 路径 |
| --- | --- |
| MSI 安装包 | `desktopApp\build\compose\binaries\main\msi\` |
| 免安装压缩包 | `desktopApp\build\compose\binaries\main\zip\intranet-password-autofill-0.1.0-windows-<arch>.zip` |
| 已展开的应用目录 | `desktopApp\build\compose\binaries\main\app\IntranetPasswordAutofill\` |

Windows 应用目录包含 `IntranetPasswordAutofill.exe`（浏览器直接把它登记为 Native Messaging 宿主）、注册脚本和扩展目录。不再附带独立的 `intranetpass-nmh.bat`。MSI 默认按当前用户安装，并允许选择安装目录。

生成 MSI 需要本机已安装 WiX Toolset。若只有压缩包，解压后即可使用。

### macOS

本仓库的 Linux 构建机不能生成可运行的 macOS 包。在 Mac 上执行：

```bash
./gradlew :desktopApp:packageInstallBundle
```

会得到 DMG 和 zip。清单指向 `IntranetPasswordAutofill.app/Contents/MacOS/intranetpass-nmh`（短跳板，再 exec 同一应用的 `--native-messaging`）。

也可以只生成当前系统的 Compose 分发：

```bash
./gradlew :desktopApp:packageDistributionForCurrentOS
./gradlew :desktopApp:createDistributable
./gradlew :desktopApp:packageInstallZip
```

`packageDistributionForCurrentOS` 与 `createDistributable` 会在应用镜像中写入 Native Messaging 跳板（如需要）和扩展目录。

## 安装桌面应用

### Linux：Debian 包

```bash
sudo dpkg -i desktopApp/build/compose/binaries/main/deb/intranetpasswordautofill_0.1.0_amd64.deb
```

安装位置是 `/opt/intranetpasswordautofill/`。启动：

```bash
/opt/intranetpasswordautofill/bin/IntranetPasswordAutofill
```

应用菜单中也会出现 **IntranetPasswordAutofill**。

### Linux：压缩包

解压后进入目录，运行 `bin/IntranetPasswordAutofill`。把目录放到固定位置，例如 `~/apps/IntranetPasswordAutofill`。之后如果挪动目录，再启动一次应用即可自动把宿主清单指到新路径。

### Windows：MSI

双击 MSI，按当前用户完成安装。默认目录类似：

`%LOCALAPPDATA%\IntranetPasswordAutofill\`

从开始菜单或安装目录中的 `IntranetPasswordAutofill.exe` 启动。

### Windows：压缩包

解压后运行 `IntranetPasswordAutofill.exe`。挪动目录后需再启动一次应用，以便自动更新宿主路径。

首次启动会进入解锁界面。没有保险库时，第一次解锁会创建本机加密文件：

| 系统 | 保险库路径 |
| --- | --- |
| Windows | `%APPDATA%\IntranetPasswordAutofill\vault.ipvault` |
| macOS | `~/Library/Application Support/IntranetPasswordAutofill/vault.ipvault` |
| Linux | `~/.local/share/intranet-password-autofill/vault.ipvault` |

主密码可以为空。空主密码会弹出风险确认：它只能防止随手打开文件，不能防止能读取本机文件的人。

桌面应用需要保持运行。关闭主窗口会隐藏到系统托盘（Windows 为右下角通知区域），进程继续运行；托盘菜单可重新打开窗口或真正退出。若当前桌面环境不支持托盘，关闭窗口仍会退出进程。浏览器扩展通过本机宿主询问已解锁的保险库；从托盘选择退出后，扩展无法取到凭据。

## Native Messaging（与桌面应用同一入口）

浏览器不会读取 Gradle 类路径。注册后清单里的 `path` 指向：

| 系统 | 路径 |
| --- | --- |
| Windows | `IntranetPasswordAutofill.exe`（浏览器启动时会附带扩展 origin；应用识别后进入 stdio 桥接模式） |
| Linux / macOS | `intranetpass-nmh` 短跳板 → `exec` 同一桌面程序 + `--native-messaging` |

浏览器连扩展时只会**短暂**拉起上述入口，把请求转到已在托盘运行的桌面实例，然后退出。你日常只需开桌面应用。

**桌面应用每次成功启动时，会自动为当前用户完成注册**（幂等：已注册也会安静写回清单 / 注册表）。失败时窗口会提示；可用下面的备用方式补注册。均为当前用户，不需要管理员：

1. **应用内手动注册（备用）。** 打开左侧 **扩展**，点击 **为当前用户注册 Native Messaging（备用）**。
2. **命令行注册。** 在安装目录执行脚本，或：

Linux：

```bash
/opt/intranetpasswordautofill/bin/IntranetPasswordAutofill --register-native-host
# 或
./register-native-host.sh
```

Windows：

```bat
IntranetPasswordAutofill.exe --register-native-host
# 或
powershell -ExecutionPolicy Bypass -File .\register-native-host.ps1
```

若浏览器显示的扩展 ID 与默认值不同，先设置 `CHROME_EXTENSION_ID` 或 `FIREFOX_EXTENSION_ID`，再重新注册。

取消注册：

```bash
./unregister-native-host.sh
# Windows:
powershell -ExecutionPolicy Bypass -File .\unregister-native-host.ps1
# 或应用参数：
--unregister-native-host
```

从源码开发时，执行 `./gradlew :desktopApp:prepareNativeHost` 生成指向 `MainKt --native-messaging` 的开发跳板，再运行 `scripts/register-native-host.sh`（或 `.ps1`）。该跳板不能当作安装包分发。

## 加载扩展

扩展尚未上架应用商店，需要以开发者模式加载安装包或仓库中的目录。安装包内路径是 `extensions/chromium` 和 `extensions/firefox`。

### Edge

1. 打开 `edge://extensions`。
2. 打开 **开发人员模式**。
3. 点击 **加载解压缩的扩展**。
4. 选择 `extensions/chromium`（含 `manifest.json` 的那一层）。
5. 把扩展固定到工具栏。扩展 ID 应为 `gnknchkoacddibpoppnalfhlbnlbhaon`。

企业策略若禁用开发人员模式，需要管理员允许后才能加载。

### Chrome

1. 打开 `chrome://extensions`。
2. 打开 **开发者模式**。
3. 点击 **加载已解压的扩展程序**，选择 `extensions/chromium`。
4. 固定到工具栏。

### Firefox

1. 打开 `about:debugging#/runtime/this-firefox`。
2. 点击 **临时载入附加组件**。
3. 选择 `extensions/firefox/manifest.json`。
4. 确认附加组件 ID 为 `intranetpass@mmsuo`。

临时加载在 Firefox 重启后会消失，需要重新载入。

## 解锁、凭据和填充

1. 启动桌面应用，输入主密码解锁。空主密码需再次确认。
2. 打开 **凭据**，保存登录页的精确 host（例如 `portal.intranet.local`）及用户名和密码。不要写协议、路径或通配符。`app.portal.intranet.local` 不会命中 `portal.intranet.local`。
3. 在浏览器打开该内网登录页。页面加载时不会自动填充。
4. 点击登录框旁的小图标选择账号，或点击工具栏上的扩展图标。
5. 仅当保险库已解锁、当前 host 有匹配凭据、并且页面上能找到密码框时，才会填入用户名和密码。多条凭据时先在框旁面板或工具栏弹出页选择账号。

下列情况不会填充，框旁面板或弹出页会说明原因：

- 桌面应用未运行
- 保险库已锁定
- 没有该 host 的凭据
- 页面上找不到密码框

扩展只填用户名和密码，不提交表单，不填验证码或其他字段，也不把密码发到外网。

## 导入导出

解锁后打开 **导入 / 导出**：

- 加密备份 `.ipbak` 可在另一台已安装本应用的电脑上导入。
- 明文 JSON 含全部密码，只在需要人工查看时导出。

## 常见问题

**扩展提示找不到宿主。** 先确认桌面应用已成功启动过一次（启动会自动注册），必要时在 **扩展** 页手动注册，然后**重新加载扩展**或重启浏览器。用自定义 `--user-data-dir` 启动 Chrome / Edge 时，还要把宿主清单放到该配置目录的 `NativeMessagingHosts` 中。

**扩展提示桌面应用未运行。** 只启动桌面应用并解锁即可；确认数据目录中有 `bridge.json`。不要去找或手动运行旧的 `intranetpass-nmh.bat`。

**挪动了安装目录。** 再启动一次桌面应用即可自动重新注册，让清单指向新的桌面程序路径。

**Linux 无法弹出窗口。** 需要图形界面。服务器或无头环境只能编译，不能使用桌面窗口。

**合并本改动后。** 启动一次桌面应用（自动重注册），在浏览器中重新加载扩展；之后只需运行桌面应用。
