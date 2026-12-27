# 阅读听书 (ReadAloud)

功能:导入 epub/txt、自动分章、使用 Google 语音合成朗读(语速/语调可调)、字体大小、悬浮窗控制、
书架文件夹(新建/重命名/删除)、拖拽排序与拖进文件夹、收藏、书签、搜索、扫描手机文件夹导入。

## v1.1(阶段1)更新
- 书架:网格(类似掌阅)/列表两种视图,菜单可切换;文件夹显示 2×2 缩略拼贴。
- 一键排序:手动、导入时间、修改时间、拼音(书名)、作者、CP,可升/降序。
- 书可拖进文件夹(网格和列表都行);仅「手动」排序下才能拖动换位置。
- 每本书可编辑 作者 / CP / 标签 / 任意自定义字段(书的「⋮」→ 编辑作者 / CP / 标签),并可按作者、CP、标签筛选、搜索。
- 导入时自动统计每本书字数(旧书打开书架后自动补算),EPUB 自动读取作者。
- 书签可选 6 种颜色;阅读页「书签列表」只显示本书书签。
- 「我的收听」:累计天数、累计万字、累计小时。

## v1.2(阶段2)更新
- 精确到句的朗读:暂停后从当前句继续;上一句/下一句;点击正文任意位置从那一句开始读;当前句高亮。退出后下次打开从上次的句子继续。
- 离线音库(sherpa-onnx):菜单「语音库」下载 Kokoro、MeloTTS、Piper 中英文声音;可为中文、日语、英语分别指定默认音库;未指定的语言仍用系统语音。
- 下载慢可改下载地址前缀,或在浏览器下载 tar.bz2 后用「导入本地包」。

## v1.3(阶段2.5)更新
- 日语离线音库:piper-plus(つくよみちゃん),用 OpenJTalk 处理日语读音。语音库页面下载(模型约40MB+词典约102MB,来自 HuggingFace),设为「日语」默认即可。
- 构建时 GitHub Actions 会自动下载 piper-plus 的 Android 原生库(已校验 SHA-256)。

## 方式 A:不装任何软件,用 GitHub 在线编译 APK
1. 注册/登录 github.com,新建一个私有仓库 (New repository)。
2. 把本压缩包解压后的全部文件(含隐藏的 .github 文件夹)上传到仓库根目录。
3. 打开仓库的 Actions 页 -> Build APK -> Run workflow。
4. 约 3~6 分钟后,进入这次运行记录,在 Artifacts 里下载 ReadAloud-debug-apk,解压得到 app-debug.apk,发到手机安装。

## 方式 B:Android Studio
1. 安装 Android Studio,File -> Open 选择本文件夹,等待 Gradle 同步完成。
2. 菜单 Build -> Build Bundle(s)/APK(s) -> Build APK(s)。
3. APK 在 app/build/outputs/apk/debug/app-debug.apk。
