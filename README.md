# AgencyOS Android · 0.3.0 本地预览

原生 Android Activity + 随 APK 签名的移动界面。支持 Android 8.0（API 26）以上，目标 API 35。需要较新的系统 WebView；Android 系统版本本身不保证浏览器兼容。客户端复用 AgencyOS 的权限、API、Socket.IO 与房间逻辑，不在手机重做规则引擎。静态界面在本地；登录、游戏数据、团桌和动态资源仍需联网。

## 使用

- 日常试用选择 `build/AgencyOS-preview.apk`（`ink.agencyos.android`），首次启动选择 `https://trpg.agencyos.ink`、`https://trpg.farstar.live` 或自己信任的 HTTPS 服务器根地址。自托管服务需要兼容的 API 及 `/socket.io`，不支持子路径、明文 HTTP、自签证书例外或 IPv6 字面量。不同站点的登录存储彼此独立。
- 首页右上角方块按钮切服；切换会销毁当前页面，先保存草稿。切服和进入后台均不等同于注销。离开共用设备前，请点“我的 → 退出登录”。进程被回收后可能需要重新登录。没有自动保存密码或强制保持登录。
- 支持手机聊天、CoC7 调查、TA 外勤、通用桌、书架与账号等界面。系统返回优先退出全屏、关闭可安全关闭的面板或返回历史。已编辑或未知弹窗请使用界面内的取消或保存。后台不含常驻服务或推送；不支持离线提交。
- “我的 → 客户端设置”可选字号、方向、前台团桌常亮、掷骰触感、节省流量和减少动效。可清理本站封面、规则书副本，不清理地图底图。诊断文本仅含设备版本和网络状态。检查版本只读当前服务公布的版本号，不自动下载或安装。
- 保留公开聊天草稿默认关闭。开启后只在本机保存全桌普通文本，24 小时内重新登录原账号、重新取得对应房间权限后可回填，不自动发送。私聊、受限频道、骰令和识别出的敏感文本不保存；不保证识别所有敏感信息。关闭偏好或主动注销会清理。浏览器存储不可用、写入未提交或系统清理时仍可能丢失，重要内容请另存。
- 文件选择与保存走 Android 系统文档选择器，应用不申请存储权限。页面已生成的 Blob/Data 文件按块保存，上限 64 MiB；超长封存、非 Blob 外链下载、打印等请在桌面完成。文件写入中断可能留下不完整文件。
- 仅用 `build/AgencyOS-usb.apk`（`ink.agencyos.android.usb`）做隔离测试。它开放 WebView 调试，允许回环 HTTP；不要用真实账号或分发该版本。日常预览版关闭 WebView 调试、禁止明文流量。两个版本都只声明 INTERNET、ACCESS_NETWORK_STATE。不要把本地预览签名当作正式发行签名。

## 从源构建

本仓库维护原生宿主、Android 文件保存适配器和构建与验收入口。请在同级目录检出 `AgencyOS-Mobile`，共享前端、补丁及测试由它维护，无需下载鸿蒙仓库。构建时读取匹配版本的 [AgencyOS](https://github.com/Slintchen/AgencyOS) Web 来源树，不覆盖其 dist。需要 JDK 17、Android SDK Platform 35 + Build Tools 35.0.1、Node 22.18+（本次 24.22.1）、Python 3.10+。设置 `ANDROID_SDK_ROOT` 指向已配置的 SDK，或使用本机忽略目录 `.tools/platform/android-35`、`.tools/build-tools/android-15`。无需 Gradle。构建器会在 `.runtime` 内创建本地预览密钥及其口令；两者都不要分享，保留它们以便同签名覆盖安装。

Web 基线 `e65bafc0ee81505af2817e0b96e389c12950b368`（契约 1.62.0），已包含移动扩展点，**不要套用旧补丁**。按上游锁文件提供 workspace 依赖，测试时另需已构建的服务端、模块 SDK、示例与剧本工厂。共享仓提供 `node scripts/check-both.mjs` 做两个宿主的 Web 构建校验。

在本仓库根目录，PowerShell 示例：

```powershell
$env:AGENCYOS_ROOT='D:\AI Project\AgencyOS\.agents\worktrees\rc-01-store-01'
node scripts/check.mjs
python scripts/build.py --usb
```

去掉 `--usb` 只产出日常预览版。`--skip-web` 只可用于已核实 `.runtime/assets/web` 新鲜的原生调试。构建依次执行 Vite、AAPT2、javac、D8、zipalign、apksigner 并复核签名和对齐。密钥、构建产物和测试账号均不进 Git。分发前还需独立发行密钥、合规审查以及提供对应源代码；许可见 LICENSE 和各上游组件声明。

## 回归

```powershell
node ../AgencyOS-Mobile/tests/clone.mjs
python ../AgencyOS-Mobile/mobile/lifecycle/test_back.py
javac --release 8 -encoding UTF-8 -d .runtime/origin app/src/main/java/ink/agencyos/android/OriginPolicy.java tests/OriginPolicyTest.java
java -cp .runtime/origin ink.agencyos.android.OriginPolicyTest
# 本机 127.0.0.1:27017 MongoDB；仅限测试，随机新库，最长 30 分钟
node ../AgencyOS-Mobile/tests/fixture.mjs
```

等控制台显示 Fixture ready 后，在另一个终端的本仓库目录运行（需要 Python Playwright 与 Chromium）：

```powershell
python tests/apk_ui.py
# 验收完成后，正常清理本轮数据库与临时账号
New-Item -ItemType File ../AgencyOS-Mobile/.runtime/fixture/stop
```

`tests/apk_ui.py` 在桌面 Chromium 里直接读取日常版 APK 的静态文件，API、数据库、WebSocket 使用隔离服务；**不等于真机验收**。截图位于 `../AgencyOS-Mobile/.runtime/qa/`。如要另做真机验收，先确认设备授权与包名，再安装 USB 版（系统确认需本人操作），`adb -d reverse --no-rebind tcp:5378 tcp:5378`，启动后选择 USB 测试服；仅使用 `../AgencyOS-Mobile/.runtime/fixture/ready.json` 内本轮生成的临时账号，切勿上传此文件。

真机脚本需要 Python Playwright 支持 `connect_over_cdp(no_defaults=True)`，设置 `ADB` 环境变量指向已授权的 adb。仅限 USB 版进程，先手动选 USB 测试服，再在 PowerShell 执行：

```powershell
$appPid = (& $env:ADB -d shell pidof ink.agencyos.android.usb).Trim()
if ($appPid -notmatch '^\d+$') { throw 'USB app is not running' }
& $env:ADB -d forward --no-rebind tcp:15378 localabstract:webview_devtools_remote_$appPid
if ($LASTEXITCODE) { throw 'Local debug port already in use' }
python tests/device.py
```

脚本从登录页或该次 KP 首页开始，实际输入聊天、掷骰、检查桌内刷新、打开手册与沙盘、逐层退出及再唤起输入法、后台恢复与续团，结束在已登录的 USB 首页。可在 CoC7 房间聊天页、键盘收起时独立运行 `python tests/fullscreen_ime.py`。验收后在“我的”注销，切服回到选择页。只移除本次创建的映射：`adb -d forward --remove tcp:15378` 及 `adb -d reverse --remove tcp:5378`，正常停止夹具。
