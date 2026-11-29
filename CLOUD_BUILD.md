# 云端编译 APK 操作指南（无需安装 Android Studio）

这份指南帮你把 `KidsGuard` 源码传到 GitHub，由云端自动编译出两个 APK，然后下载安装到手机和电视。**全程不需要在本机装 JDK、Gradle 或 Android Studio。**

---

## 一、准备工作

1. 注册一个 GitHub 账号：https://github.com/signup （已有账号可跳过）
2. 登录 GitHub：https://github.com/login

---

## 二、创建仓库

1. 打开 https://github.com/new
2. 填写仓库名，例如 `KidsGuard`（任意名称均可）
3. **仓库类型选 Public（公开）**——公开仓库的 Actions 完全免费，私有仓库每月只有 2000 分钟免费额度（本项目编译一次约 3～5 分钟，也够用）
4. **不要勾选** "Add a README file"、".gitignore"、"License"——保持空仓库
5. 点击 **Create repository**

---

## 三、上传源码（关键步骤）

### 方法 A：网页直接上传（推荐，不用装 git）

1. 在你创建好的空仓库页面，点击 **"uploading an existing file"** 链接（或 "Add file" → "Upload files"）
2. 打开 Windows 资源管理器，进入 `KidsGuard` 文件夹
3. **先显示隐藏文件夹**：资源管理器顶部菜单 → 查看 → 显示 → 勾选 **"隐藏的项目"**。这一步很重要，否则会漏掉 `.github` 文件夹，导致自动编译不触发
4. 在 `KidsGuard` 文件夹里 **全选所有内容**（包括 `.github` 文件夹、`build.gradle`、`settings.gradle`、`gradle.properties`、`tvapp` 文件夹、`phoneapp` 文件夹、`README.md`），全部拖到网页的上传区域
5. 等待上传完成，页面底部填写提交信息如 `Initial commit`，点击 **Commit changes**

### 方法 B：git 命令行（已安装 git 的话）

在 `KidsGuard` 文件夹里打开 Git Bash，执行：

```bash
git init
git add .
git commit -m "Initial commit"
git remote add origin https://github.com/你的用户名/KidsGuard.git
git branch -M main
git push -u origin main
```

注意把 `你的用户名` 和 `KidsGuard` 换成你自己的仓库地址。

---

## 四、等待自动编译

1. 上传完成后，点击仓库顶部的 **Actions** 标签页
2. 左侧会看到 **Build KidsGuard APKs** 工作流，右侧显示运行状态：
   - 黄色圆点 = 正在编译（约 3～5 分钟）
   - 绿色对勾 = 编译成功
   - 红色叉号 = 编译失败（点进去看日志，把报错发给我）
3. 点击绿色的那次运行记录，进入详情页
4. 页面底部 **Artifacts** 区域会看到 **KidsGuard-APKs**，点击下载（得到 zip 包）

---

## 五、解压并安装

解压下载的 zip，里面有两个 APK：

| APK 文件 | 安装到 |
|---|---|
| `KidsGuard-Phone.apk` | 你的 Android 手机（家长端） |
| `KidsGuard-TV.apk` | 小米电视（受控端） |

**手机安装**：把 `KidsGuard-Phone.apk` 传到手机，点击安装。系统会提示"禁止安装未知来源应用"，按提示允许即可。

**电视安装**（三种方式任选）：
1. **U 盘安装**：APK 拷到 U 盘，插电视，用电视的文件管理器打开安装
2. **ADB 安装**（需先开启电视的 ADB 调试）：
   ```bash
   adb connect 电视IP:5555
   adb install KidsGuard-TV.apk
   ```
3. **小米电视助手**：手机上的"小米电视助手"App 有"远程安装"功能

---

## 六、电视端必须执行的授权命令

电视端有两个权限无法通过普通界面授予，需要用 ADB 执行（一次即可）：

```bash
# 1. 授予使用情况统计权限（精确计时必需）
adb shell pm grant com.kidsguard.tv android.permission.PACKAGE_USAGE_STATS

# 2. 设为默认桌面（孩子打开后直接进入儿童桌面）
adb shell cmd package set-home-activity com.kidsguard.tv/com.kidsguard.tv.MainActivity
```

如果电视没有开启 ADB 调试：设置 → 账号与安全 → 开启 ADB 调试（不同固件路径略有差异，可搜"小米电视 开启 ADB"）。

---

## 七、常见问题

**Q：Actions 页面没有工作流？**
A：检查 `.github/workflows/build-apk.yml` 是否上传成功。Windows 资源管理器默认隐藏 `.github` 文件夹，必须开启"显示隐藏的项目"后再上传。

**Q：编译报错"目录不包含 Gradle 构建 / does not contain a Gradle build"？**
A：这是源码多套了一层文件夹——上传时把整个 `KidsGuard` 文件夹拖进去，导致仓库里变成 `KidsGuard/KidsGuard/settings.gradle`。当前 workflow 已改为**自动查找 `settings.gradle` 所在目录**，无论源码在根目录还是子目录都能构建。若仍报错，点开构建步骤日志，第一行 `settings.gradle located at ...` 会显示它找到的位置，把那行发我。

**Q：编译失败，红色叉号？**
A：点进失败的运行记录，展开红色步骤看日志，把报错信息发给我，我帮你修。

**Q：下载的 APK 安装时提示"应用未安装"？**
A：检查是否装错了端——手机装 Phone、电视装 TV。另外确认电视/手机的 Android 版本 ≥ 7.0（minSdk 24）。

**Q：孩子按 HOME 键能退出儿童桌面？**
A：这是柔性方案的固有限制。要完全锁死需要 Kiosk 硬锁方案，但那会牺牲成人日常使用的便利性，且与最初选定的"柔性管控"不符。如果需要，我可以另外实现。

**Q：APK 更新后要重新授权吗？**
A：只要 `applicationId` 不变（`com.kidsguard.tv` / `com.kidsguard.phone`），覆盖安装不会丢失配置和权限。

---

## 八、后续的便利之处

配置好之后，每次我修改源码，你只需把改动的文件重新上传到 GitHub，Actions 就会自动重新编译，不用再手动装任何开发环境。
