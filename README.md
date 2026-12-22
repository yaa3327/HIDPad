# 万能输入（HIDPad）

把安卓手机变成通用的蓝牙 HID 输入设备，电脑、电视盒子、车机、游戏主机都能直接识别，不需要在另一端装任何软件。

## 功能

四个页面，随时切换：

- **鼠标**：整块触控板 + 左/右/中键 + 滚轮上下
- **键盘**：常用键、F 键、编辑键、组合键、符号，支持 Ctrl/Alt/Shift/Win 组合
- **遥控**：方向、确认、返回、音量、媒体控制，可开空中鼠标（陀螺仪控制光标）
- **手柄**：横屏全屏，Xbox 360 布局 —— 左侧左摇杆 + 十字键，右侧 ABXY + 右摇杆，左右边缘竖条 LT/RT 扳机（带开度、松手回弹），顶行 `LB L3` / `R3 RB`，中间触控板，触控板下方主页，最底部返回/开始，顶行中间是电量与全屏退出

## 连接方式

- 支持 **BLE HID** 与 **经典蓝牙 HID** 两种通道，广播名 `YaaPad`
- 首次配对后可在系统蓝牙列表里直接看到「键盘/鼠标/手柄」设备
- 手柄使用标准 9 字节输入报告：`[0..1]` 16 位按钮（小端，X360 标准位 1..16）、`[2]` hat（0 上 / 2 右 / 4 下 / 6 左，15 松开）、`[3..4]` X/Y 左摇杆、`[5..6]` Rx/Ry 右摇杆、`[7]` Z 左扳机、`[8]` Rz 右扳机；轴均为 0..255，摇杆中位 128
- 扳机声明为 `Generic Desktop` 页的 `Z(0x32)` / `Rz(0x35)`，Linux 内核对上 `ABS_Z` / `ABS_RZ`，开度连续
- 不要在同一段里再叠 `Simulation` 页的 `Brake/Accelerator`：描述符会涨到 254 字节，手机蓝牙栈拼 `HIDDescriptorList` 时内层序列长度写错，主机 BlueZ 解析失败（`Missing or invalid HIDDescriptorList SDP attribute`），整条 HID 记录被丢弃，鼠标键盘手柄全不可用。描述符保持在 248 字节以内

## 构建

```
JDK 17 + AGP 8.11.1 + Gradle 8.14 + compileSdk 35
minSdk 28 / targetSdk 33，纯 framework，无 AndroidX 依赖

gradlew.bat assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

签名需要自己在根目录放 `keystore.properties`：

```
storeFile=你的.jks路径
storePassword=...
keyAlias=...
keyPassword=...
```

该文件与 `local.properties` 已在 `.gitignore` 中，不会上传。

## 说明

- 包名：`com.yaa3327.hidpad`
- 手柄按键映射为 Xbox 360 标准位，游戏内可直接使用；如需游戏震动反传，需要 PC 端 ViGEmBus 桥接，本项目暂不包含
