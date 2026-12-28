# WatchPad

**English** · [简体中文](#简体中文) · [Download APK / 下载 APK · 1.0 beta](https://github.com/ChenDanCMU/WatchPad/releases/download/v1.0-beta/WatchPad-1.0-beta.apk)

Use an Android watch as a wireless touchpad and keyboard for a computer running [KDE Connect](https://kdeconnect.kde.org/). The watch connects directly to KDE Connect over Wi-Fi or Tailscale. No phone or additional desktop server is required.

![Moving the pointer and scrolling a page with a CD20Max watch](demo.gif)

**CD20Max** · [Download the original demo (MP4, 12 seconds)](https://raw.githubusercontent.com/ChenDanCMU/WatchPad/main/demo.mp4)

**AI-assisted development:** WatchPad was developed with help from AI coding agents, including GPT-6.3 Astra, DeepSeek V4.1 Flash, and Gemini Neon, among others.

## Pair a computer

1. Use a watch running Android 9 or later and a desktop running KDE Connect with protocol **8** and the **Remote Input** plugin enabled. The interface is designed for a 408 × 502 portrait display with rounded corners.
2. Connect both devices to the same trusted network. Open WatchPad and select the computer. For Tailscale, connect both devices to the same tailnet and enter the computer’s Tailscale IPv4 address in the device list.
3. Request pairing **from the watch**. Check that the codes match, then accept the request for **Watch Pad** on the computer.

WatchPad opens the touchpad automatically when the last computer reconnects. To switch computers, **hold the keyboard icon** and tap another connected computer. Hold a computer’s name to manage pairing.

**Language:** The first launch uses Chinese on a Chinese-language system and English otherwise. Tap **中文** or **EN** at the top of the device list to switch. WatchPad remembers the selection.

## Gestures

| On the watch | On the computer |
| --- | --- |
| Slide one finger | Move the pointer |
| Tap once or twice | Left-click or double-click |
| Hold outside the keyboard icon, then move | Drag until you lift your finger |
| Tap with two fingers | Right-click |
| Slide two fingers vertically | Scroll with the content following your fingers |
| Tap the keyboard icon | Open the keyboard |
| Hold the keyboard icon | Return to the device list |

The touchpad ignores the system Back action to prevent accidental exits. Other screens use normal system navigation.

## Type or dictate

Click the field you want to type into on the computer. Individual keys and shortcuts take effect immediately. The shortcut layout targets Windows.

To review a message first, open the text editor. Use the system input method, the built-in character keys, or speech recognition. Tap **Send** to send the whole draft without adding Enter. Check the desktop before retrying: the draft stays selected and KDE Connect does not confirm insertion into the target app.

Speech recognition depends on the watch’s installed services. If the voice button is unavailable, try the microphone on the system keyboard. The speech provider may process audio online.

## Connection tips and privacy

- Discovery uses UDP port 1716. Guest networks and firewalls can prevent devices from reaching one another. Check KDE Connect’s network permissions on a trusted network. mDNS-only discovery and protocol 7 are unsupported.
- A saved Tailscale address directs discovery through the VPN instead of broadcasting on Wi-Fi. Clear the address and save to resume local discovery.
- The watch stores its pairing key in Android Keystore and remembers trusted peer certificates, the last computer and an optional IP address locally. Pair only with computers you trust. Input goes to the focused desktop window.

## Build from source

Install JDK 17, Android SDK Platform 34, Build Tools 34.0.0 and Platform Tools. Set `JAVA_HOME` and `ANDROID_HOME` or specify the Android SDK path in an untracked `local.properties` file.

```sh
./gradlew :app:packageWatch
adb install -r dist/WatchPad.apk
```

In Windows PowerShell use `.\gradlew.bat :app:packageWatch`. The task produces a **debug-signed** APK. The application ID is `watch.pad`. To keep existing pairings, update with the same signing key. Uninstalling clears the pairing identity.

### Gesture checks

With the app installed and a single test device attached, run:

```sh
./gradlew :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w watch.pad.test/watch.pad.GestureChecks
adb uninstall watch.pad.test
```

The checks use an isolated touchpad and do not send clicks to a computer. Check pairing, language switching and desktop input separately on real devices.

## License

WatchPad uses the [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE). Section 2 excludes Anthropic, PBC and the other parties it defines. Independent users may choose their own tools for their own non-Anthropic purposes. Third-party components retain their own licenses.

---

## 简体中文

[English](#watchpad) · **简体中文** · [下载 APK · 1.0 beta](https://github.com/ChenDanCMU/WatchPad/releases/download/v1.0-beta/WatchPad-1.0-beta.apk)

**腕上触控 WatchPad** 让 Android 手表成为电脑的无线触摸板和键盘。手表通过 Wi-Fi 或 Tailscale 直连电脑上的 [KDE Connect](https://kdeconnect.kde.org/)，无需手机中转或另装电脑端服务。

![用 CD20Max 手表移动电脑指针、滚动网页](demo.gif)

**CD20Max** · [下载原始演示视频（MP4，12 秒）](https://raw.githubusercontent.com/ChenDanCMU/WatchPad/main/demo.mp4)

**AI 辅助开发声明：** 本项目使用了包括但不限于 GPT-6.3 Astra、DeepSeek V4.1 Flash 和 Gemini Neon 在内的 AI 编程智能体辅助开发。

### 连接电脑

1. 手表需要 Android 9 或更高版本，界面按 408 × 502 像素圆角竖屏设计。电脑端需要支持协议 **8** 的 KDE Connect，并启用「远程输入」插件。
2. 两台设备接入同一个可信局域网，在手表上打开应用并选择电脑。如果使用 Tailscale，先让两台设备连入同一虚拟网络，再从设备列表手动输入电脑的 Tailscale IPv4 地址。
3. **从手表发起配对**。核对两端配对码一致后，在电脑上接受来自 **Watch Pad** 的请求。

再次打开时，应用会自动连接上次使用的电脑并进入触摸板。要切换电脑，**长按底部键盘图标**回到列表，轻点另一台已连接的电脑。长按电脑名可管理配对。

**切换语言**：首次打开时，中文系统默认使用简体中文，其他系统默认使用英文。点设备列表顶部的 **EN** 或 **中文** 切换，应用会记住选择。

### 触摸板手势

| 手表操作 | 效果 |
| --- | --- |
| 单指滑动 | 移动指针 |
| 单指轻点或连点两次 | 左击或双击 |
| 在键盘图标外长按再移动 | 拖动，松手释放 |
| 双指轻点 | 右击 |
| 双指上下滑动 | 页面内容跟随手指滚动 |
| 轻点键盘图标 | 打开键盘 |
| 长按键盘图标 | 返回设备列表 |

触摸板忽略系统返回，避免从边缘起手时意外退出。其他页面仍可用系统返回手势。

### 按键与语音输入

先在电脑上选中目标输入框。单个按键和快捷键点按后立即生效，快捷键按 Windows 布局设计。

如果想先检查文字，进入整段编辑，用系统输入法、内置英数键盘或语音识别输入。点「发送」一次性输入整段文字，不追加回车。发送后保留并选中全文；KDE Connect 无法确认目标应用是否收到了文字，重试前请看一眼电脑，避免重复输入。

语音识别依赖手表安装的服务。如果独立语音识别不可用，可尝试系统输入法上的麦克风键。语音服务商可能会联网处理音频。

### 连接排查与隐私

- 设备发现使用 UDP 1716 端口。访客网络、设备隔离或防火墙可能阻止互访。请在可信网络上检查 KDE Connect 的网络权限。当前不支持仅靠 mDNS 发现设备或使用协议 7 的电脑。
- 保存 Tailscale 地址后，应用通过 VPN 定向发现电脑，停止 Wi-Fi 广播。清空地址并保存可恢复局域网广播。
- 配对私钥保存在手表的 Android Keystore 中，已信任的电脑证书、上次使用的电脑和手动填写的 IP 地址保存在应用本地。只与可信电脑配对，输入会发往电脑当前聚焦的窗口。

### 从源码构建

安装 JDK 17、Android SDK Platform 34、Build Tools 34.0.0 和 Platform Tools。配置 `JAVA_HOME` 与 `ANDROID_HOME`，也可以在不提交的 `local.properties` 里指定 SDK 路径。

```powershell
.\gradlew.bat :app:packageWatch
adb install -r dist/WatchPad.apk
```

在 macOS 或 Linux 上使用 `./gradlew :app:packageWatch`。输出为**调试签名**的 APK，应用 ID 为 `watch.pad`。要保留现有配对，请使用相同签名密钥覆盖安装。卸载应用会清除配对身份。

### 手势检查

安装应用并连接一台测试设备后运行：

```powershell
.\gradlew.bat :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w watch.pad.test/watch.pad.GestureChecks
adb uninstall watch.pad.test
```

测试使用独立的触摸板视图，不向电脑发送点击。配对、语言切换和桌面端输入效果需另行实测。

### 项目许可

WatchPad 采用 [MIT + NO CLAUDE 许可证（MITNC-1.0）](LICENSE)。第 2 条明确排除 Anthropic, PBC 及该条定义的其他主体。独立用户为自身目的使用本项目且不为 Anthropic 服务时，仍可自行选择工具。第三方组件保留各自的许可证。
