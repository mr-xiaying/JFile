<p align="center">
  <img src="frontend/public/favicon.svg" width="96" alt="JFile" />
</p>

<h1 align="center">JFile</h1>

<p align="center">
  <strong>局域网零配置闪传 + 跨端实时剪贴板 + 临时云盘</strong><br/>
  一个 JAR，双击启动；手机和电脑浏览器打开即用，不装客户端、不注册账号、不经过任何云服务器。
</p>

<p align="center">
  <a href="https://github.com/mr-xiaying/JFile/actions/workflows/ci.yml"><img src="https://github.com/mr-xiaying/JFile/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <img src="https://img.shields.io/badge/Java-17-18181B" alt="Java 17" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.2-18181B" alt="Spring Boot 3.2" />
  <img src="https://img.shields.io/badge/React-19-18181B" alt="React 19" />
  <img src="https://img.shields.io/badge/SQLite-18181B" alt="SQLite" />
  <img src="https://img.shields.io/badge/License-MIT-FF4F00" alt="License MIT" />
</p>

<p align="center">
  <a href="https://github.com/mr-xiaying/JFile/releases/latest"><strong>⬇ 下载最新版（Releases）</strong></a>
  ·
  <a href="#三分钟上手windows">三分钟上手</a>
  ·
  <a href="#使用说明书">使用说明书</a>
  ·
  <a href="#常见问题">常见问题</a>
</p>

![JFile 界面预览](docs/images/preview.svg)

## 这是什么？适合谁？

JFile 跑在你自己的电脑上，把这台电脑变成局域网里的“中转站”：

- 📱 **手机 ↔ 电脑传文件**：不用数据线、不用微信文件传输助手、不用网盘限速，同一 Wi-Fi 下浏览器打开就能传，速度只受局域网带宽限制。
- 📋 **跨端剪贴板**：电脑复制一段文字/一张截图，手机上立刻能看到；反过来也一样。
- 🗂️ **临时云盘**：文件带有效期（1 小时 / 24 小时 / 7 天），到期自动清理，不占硬盘。
- 🔒 **数据不出家门**：所有文件只存在你电脑的硬盘上，不上传任何服务器；新设备要输入配对 PIN 才能进来。
- 👑 **主机说了算**：运行 JFile 的电脑是最高权限；其他设备默认只能删自己传的文件，删除全部、修改设置等权限由主机逐台授予、随时收回。

适合宿舍、家庭、办公室、小团队在同一局域网内互传文件和文本的场景。

## 三分钟上手（Windows）

> 前提：电脑装了 **Java 17**（JDK 或 JRE 都行）。没装的话去 [Adoptium](https://adoptium.net/temurin/releases/?version=17) 下载 Temurin 17 安装包，一路下一步即可。

1. 到 [Releases](https://github.com/mr-xiaying/JFile/releases/latest) 下载三个文件：
   `JFile-2.1.0.jar`、`start.bat`、`create-shortcut.bat`。
2. 把它们放进同一个文件夹，建议放在非系统盘，例如 `D:\JFile`。
   > ⚠️ 不要放在需要管理员权限的目录（如 `C:\Program Files`），数据会写不进去。
3. 双击 **`create-shortcut.bat`**，桌面上会出现 JFile 快捷方式（图标自动生成）。
4. 双击桌面 **JFile 图标**：没有黑框，浏览器会自动打开 JFile 页面。右下角托盘区会出现 JFile 图标。
5. 手机连上**同一个 Wi-Fi**，点页面右上角「扫码连接」，用手机扫码，输入页面上的配对 PIN，完成。
6. 开始传文件吧：把文件拖进浏览器页面，或者点上传区选择文件；手机端点上传区选文件即可。

以后每次使用：双击桌面图标 → 传文件 → 用完右键托盘图标「退出 JFile」。就这么简单。

### 其他启动方式

| 方式 | 怎么做 |
|---|---|
| Windows 静默启动 | 双击 `start.bat`（无黑框，托盘退出） |
| Windows / Linux / macOS 命令行 | `java -jar JFile-2.1.0.jar`（控制台会打印局域网地址和配对 PIN） |
| Linux / macOS 脚本 | `./start.sh`（没有 JAR 时自动打包，参数透传） |
| 从源码构建 | `mvn clean package`，产物在 `target/JFile-2.1.0.jar` |

启动成功后控制台（命令行方式）会打印：

```text
============================================================
  JFile v2 已启动
  本机访问: http://localhost:8080/
  局域网访问: http://192.168.1.10:8080/  (WLAN)
  配对 PIN: 123456   （新设备首次访问时输入）
============================================================
```

本机用 `localhost:8080` 打开免配对；其他设备用局域网地址打开，首次需要 PIN 或扫码配对。

## 使用说明书

### 文件

- **上传**：拖拽到页面任意位置，或点击上传区选择（可多选）。上传时显示进度、速率和预计剩余时间；传相同内容的文件会“秒传”（内容去重，只存一份）。
- **有效期**：上传前在顶部选 1 小时 / 24 小时 / 7 天，到期自动删除。默认 7 天，可在设置里改。
- **下载 / 预览**：点下载图标保存；图片、音视频、PDF、纯文本可在线预览，其他类型强制下载（防恶意网页）。
- **复制直链**：点链接图标复制下载地址，发给局域网内已配对的设备可直接下载。
- **搜索**：顶部搜索框按文件名过滤。
- **删除**：普通设备只能删自己上传的文件；主机和被授予「删除全部」的设备可删任意文件。
- **实时同步**：任何设备上传/删除，其他设备页面自动刷新，不用手动 F5。

### 剪贴板

- 输入文字点「发送」，或直接 `Ctrl+V` 粘贴截图发送（图片自动上传）。
- 所有已配对设备实时收到，点「复制」即可拿走。
- 普通设备只能删自己发的记录；清空全部需要主机或「删除全部」权限。

### 设置（主机或被授权设备可见）

- **存储空间**：单文件大小上限、总存储空间（勾选「不限」即不设上限）、新文件默认存活时间。改完点「保存设置」，立即生效且重启不丢。
- **文件存放位置**：默认在程序旁 `jfile-data/blobs/`。点「更改位置」填任意绝对路径（如 `D:\JFileFiles`，不存在会自动创建），确认后自动迁移：复制并逐个校验，全部成功才切换，旧位置保留作备份，失败则原位置不变。
- **设备权限**（仅主机）：每台配对过的设备都在这里，可以改名、开关「删除全部文件与记录」「修改设置」两个权限、踢下线（权限保留）或忘记设备（权限一并清掉）。权限会被记住，设备重新配对后仍在；收回立即生效。

### 系统托盘（Windows）

右键托盘图标：打开 JFile 网页、显示扫码连接、打开数据目录、创建桌面快捷方式、退出 JFile。双击托盘图标直接打开网页。

已经在运行时再次双击桌面图标不会报错，只会打开已有实例的页面；如果 8080 端口被别的程序占用，会弹窗提示，换个端口启动即可（见下方参数）。

### 数据存在哪？

```text
JFile 文件夹/
├── JFile-2.1.0.jar
├── start.bat / create-shortcut.bat
└── jfile-data/            ← 数据目录（自动生成，就在程序旁边）
    ├── blobs/             ← 默认文件存放位置（可迁移到别处）
    ├── tmp/               ← 上传临时文件
    ├── logs/jfile.log     ← 运行日志（10MB × 5 份自动滚动）
    └── jfile.db           ← SQLite 元数据（文件索引、设置、设备权限）
```

备份或换电脑：退出 JFile，把整个文件夹（或至少 `jfile-data/`）拷走即可，索引、设置、权限都在里面。

### 从旧版本升级

旧版本数据在用户主目录 `~/jfile-data` 的话：**先退出旧版**，把整个 `jfile-data` 文件夹剪切到新 JAR 旁边，**再**启动新版。顺序别反——先启动新版会生成空数据目录，看起来像文件丢了（其实还在旧位置，挪过来就好）。

## 启动参数

命令行启动时可附加参数，如 `java -jar JFile-2.1.0.jar --server.port=9000`：

| 参数 | 说明 |
|---|---|
| `--server.port=9000` | 修改端口（默认 8080） |
| `--jfile.pin=123456` | 固定配对 PIN（默认每次启动随机生成） |
| `--jfile.data-dir=D:/jfile-data` | 修改数据目录（默认程序旁 `./jfile-data`） |
| `--jfile.storage-dir=D:/JFileFiles` | 文件存放位置初始值（设置面板迁移后以持久化设置为准） |
| `--jfile.max-file-size=5GB` | 单文件上限初始值（默认 2GB，设置面板可调） |
| `--jfile.total-quota=20GB` | 总存储空间初始值（默认 10GB，设置面板可调） |
| `--jfile.default-ttl=7d` | 文件默认存活时间（默认 7 天） |
| `--jfile.open-browser=false` | 启动后不自动打开浏览器（开机自启/服务器部署） |
| `--jfile.desktop-enabled=false` | 关闭桌面集成（托盘 + 自动打开浏览器） |
| `--jfile.auth-enabled=false` | 关闭鉴权（仅可信网络，慎用） |

## 常见问题

**双击快捷方式没反应 / 浏览器没打开？**
先看托盘区有没有 JFile 图标（可能被收进 `^` 隐藏图标里），有的话右键「打开 JFile 网页」。没有的话双击 `start.bat`，或命令行 `java -jar JFile-2.1.0.jar` 看报错；日志在 `jfile-data/logs/jfile.log`。

**提示找不到 javaw.exe？**
没装 Java 17，或没设置 `JAVA_HOME`/`PATH`。装好 Temurin 17 后重试。

**端口 8080 被占用？**
弹窗会明确提示。关掉占用程序，或换端口启动：`java -jar JFile-2.1.0.jar --server.port=9000`，然后访问 `localhost:9000`。

**手机打不开页面？**
确认手机和电脑连的是同一个 Wi-Fi（注意访客网络/5G 与 2.4G 隔离、AP 隔离会阻断）；确认 Windows 防火墙放行了 Java；地址要用局域网 IP（如 `192.168.x.x:8080`），不是 `localhost`。

**桌面图标还是旧的？**
Windows 按路径缓存图标。重新点一次托盘「创建桌面快捷方式」即可（新版图标文件名带哈希，自动绕开缓存）；还不行就重启资源管理器。

**文件传到一半断了？**
重新上传即可；相同内容会秒传补齐。下载支持断点续传。

**忘记配对 PIN？**
PIN 在主机页面「扫码连接」里能看到；命令行启动时控制台也会打印。重启 JFile 会生成新 PIN（已配对设备不受影响）。

**怎么彻底卸载？**
托盘退出 JFile，删掉桌面快捷方式和整个 JFile 文件夹（含 `jfile-data`）即可，不写注册表、不留后台服务。

## 它是怎么工作的（给开发者）

```text
  手机 / 平板 / 电脑浏览器
        │  PIN/扫码配对 · HttpOnly Cookie · SSE 实时推送
        ▼
┌──────────────────────────────────────────────┐
│  JFile 单 JAR (Spring Boot 3.2 / Java 17)     │
│  React 前端（静态资源） + /api/v2 REST + SSE   │
│  内容寻址 blobs/  ·  SQLite 元数据  ·  TTL 清理 │
└──────────────────────────────────────────────┘
```

- **内容寻址存储**：文件按 SHA-256 落盘 `blobs/aa/bb/<hash>`，原始文件名只是元数据，路径穿越与同名覆盖从根源上不存在；相同内容只存一份，引用计数管理。
- **单遍流式上传**：原始请求体边写临时文件边算哈希，256KB 缓冲常量内存，写完原子移动进 blobs；下载支持 Range 断点续传。
- **SQLite 元数据**：文件条目、引用计数、TTL、剪贴板、会话、设备权限、运行时配置，手写轻量 JDBC，无 ORM；只存令牌哈希。
- **安全模型**：PIN/扫码配对 + HttpOnly 会话 Cookie + 失败限速；主机（localhost）最高权限且不可撤销，设备管理永远仅主机；设备身份为公开 ID + 保密令牌（只存哈希），权限跨登录记住、收回立即生效；预览白名单 + `nosniff` + CSP sandbox，HTML/SVG 强制下载；Host 白名单防 DNS 重绑定；全部写操作需自定义请求头防 CSRF；错误响应不暴露本机路径。
- **容量防线**：单文件上限 + 总配额（含并发预留）+ TTL 过期清理 + 孤儿文件清扫；存放位置迁移与清理互斥、校验后切换、失败回滚。
- **桌面集成**：`javaw` 静默启动、单实例探测（端口身份校验 + 数据目录文件锁）、托盘菜单、桌面快捷方式、日志滚动。

### API 概览（/api/v2）

除配对接口外均需会话 Cookie（本机免配对）；写操作需带请求头 `X-JFile-Request: 1`。

| 方法与路径 | 说明 |
|---|---|
| `POST /auth/pair` | PIN 配对 `{pin, deviceName}` |
| `GET /auth/me` | 当前设备与权限 |
| `POST /files` | 上传：原始请求体 + 头 `X-File-Name`、可选 `X-Ttl-Seconds` |
| `GET /files?limit=&offset=&q=` | 文件列表与配额占用 |
| `GET /files/{id}/content?download=true` | 下载/预览（Range） |
| `DELETE /files/{id}` | 删除文件 |
| `GET/POST/DELETE /clipboard` | 剪贴板记录 |
| `GET /system/info` | 主机名、局域网地址、配额占用 |
| `GET /events` | SSE 实时事件流 |
| `GET/PUT /admin/config` | 设置（主机或 can_configure） |
| `POST /admin/storage-dir` | 迁移存放位置（主机或 can_configure） |
| `GET/PATCH/DELETE /admin/devices...` | 设备权限管理（仅主机） |

### 本地开发

```bash
# 后端：编译 + 52 个 JUnit 测试
mvn clean package
java -jar target/JFile-2.1.0.jar

# 前端：源码在 frontend/，产物输出到 src/main/resources/static 并随仓库提交
cd frontend
npm install
npm run dev    # 开发模式，/api 代理到 localhost:8080
npm run build  # 重新打包 JAR 即生效
```

技术栈：Java 17 · Spring Boot 3.2.5 · SQLite · JUnit 5 · React 19 · TypeScript · Vite · Tailwind CSS

## 更新日志

### v2.1.0

- 设置面板：单文件上限 / 总存储空间（可不限）、默认存活时间，立即生效、重启不丢。
- 文件存放位置可迁移到任意目录（自动创建、校验、失败回滚、旧目录留备份）；数据目录默认改到程序旁，不再写用户主目录。
- 设备权限：主机最高权限，普通设备默认只能删自己的，删除全部 / 修改设置逐台授予、随时收回、跨登录记住。
- Windows 桌面体验：静默启动、自动打开浏览器、系统托盘、桌面快捷方式、单实例、日志滚动。
- 全新界面：中文胶囊导航、设置页信息降噪、白底字标图标。
- 上传进度速率/ETA、扫码配对、SSE 实时同步等既有能力保持不变。

### v2.0.1

- 扫码自动配对，免输 PIN。

## License

[MIT](LICENSE) © 2026 mr-xiaying

---

<p align="center">如果 JFile 帮你省了事，欢迎点个 ⭐ Star，让更多人看到它。</p>
