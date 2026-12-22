# 万能输入（HIDPad）

把安卓手机变成通用的蓝牙 HID 输入设备，电脑、电视盒子、车机、游戏主机都能直接识别，不需要在另一端装任何软件。

## 功能

四个页面，随时切换：

- **鼠标**：整块触控板 + 左/右/中键 + 滚轮上下
- **键盘**：常用键、F 键、编辑键、组合键、符号，支持 Ctrl/Alt/Shift/Win 组合
- **遥控**：方向、确认、返回、音量、媒体控制，可开空中鼠标（陀螺仪控制光标）
- **手柄**：横屏全屏，Xbox 360 布局 —— 左摇杆、十字键、ABXY、右摇杆、LB/RB、LT/RT 扳机（带开度显示），中间触控板，顶部电量与退出，底部返回/开始

## 连接方式

- 支持 **BLE HID** 与 **经典蓝牙 HID** 两种通道，广播名 `YaaPad`
- 首次配对后可在系统蓝牙列表里直接看到「键盘/鼠标/手柄」设备
- 手柄使用标准 9 字节输入报告：按钮位（A/B/X/Y/LB/RB/BACK/START/L3/R3/GUIDE）、hat 方向、X/Y、LT、Rx/Ry、RT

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
