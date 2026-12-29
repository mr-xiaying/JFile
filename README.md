# JFile

[![CI](https://github.com/mr-xiaying/JFile/actions/workflows/ci.yml/badge.svg)](https://github.com/mr-xiaying/JFile/actions/workflows/ci.yml)
![Java 17](https://img.shields.io/badge/Java-17-18181B)
![Spring Boot 3.2](https://img.shields.io/badge/Spring%20Boot-3.2-18181B)
![React](https://img.shields.io/badge/React-19-18181B)
![SQLite](https://img.shields.io/badge/SQLite-18181B)
![License MIT](https://img.shields.io/badge/License-MIT-FF4F00)

局域网零配置极速闪传 + 跨端实时剪贴板 + 临时云盘。
单个 JAR 一键启动，手机/电脑浏览器打开即用，无需安装客户端、无需注册账号。

## Screenshots / 界面预览

| 桌面端 | 手机端 |
|---|---|
| ![Desktop](docs/images/desktop.png) | ![Mobile](docs/images/mobile.png) |

> 设置面板与系统托盘截图待补（`docs/images/settings.png`、`docs/images/tray.png`）。

## 核心亮点

| 亮点 | 说明 |
|---|---|
| 单 JAR 零配置启动 | 前端构建产物打包进 Spring Boot 静态资源，`java -jar` 即完整服务，运行时不需要 Node、不需要数据库服务 |
| 内容寻址存储 | 文件按 SHA-256 落盘 `blobs/aa/bb/<hash>`，原始文件名只存元数据，路径穿越与同名覆盖从根源上不存在，相同内容只存一份 |
| 6 位 PIN 配对 + 设备权限 | 新设备输入主机控制台的 PIN 完成配对，HttpOnly 会话 Cookie + 失败限速；主机（localhost）最高权限，普通设备默认只能删自己传的文件，删除全部 / 修改设置由主机逐台授予、随时收回且跨登录记住 |
| SSE 跨端实时同步 | 文件与剪贴板变更经 Server-Sent Events 实时推送，所有已配对设备自动刷新，无须手动 F5 |
| 单遍流式传输 | 原始请求体边写临时文件边算哈希，256KB 缓冲常量内存；下载支持 Range 断点续传，大文件不爆内存 |
| 容量与生命周期 | 设置面板可调单文件上限 + 总存储空间（0 表示不限，含并发预留）+ TTL 过期自动清理 + 孤儿文件清扫；文件存放位置可迁移到任意目录（自动创建、校验、失败回滚、旧目录留作备份） |
| 安全预览 | 仅图片/音视频/PDF/纯文本允许在线预览，HTML/SVG 强制下载，杜绝存储型 XSS |
| 桌面静默启动 | Windows 用 `javaw` 无黑框启动，自动打开浏览器，系统托盘菜单可开网页/扫码连接/数据目录/建桌面快捷方式/退出；重复启动只打开已有实例页面，日志滚动保留在数据目录 `logs/` |

```text
  手机 / 平板 / 电脑浏览器
        │  PIN 配对 · HttpOnly Cookie · SSE 实时推送
        ▼
┌──────────────────────────────────────────────┐
│  JFile 单 JAR (Spring Boot 3.2 / Java 17)     │
│  React 前端（静态资源） + /api/v2 REST + SSE   │
│  内容寻址 blobs/  ·  SQLite 元数据  ·  TTL 清理 │
└──────────────────────────────────────────────┘
```

## 快速开始

```bash
mvn clean package
java -jar target/JFile-2.1.0.jar
```

启动后控制台会打印局域网访问地址与 6 位配对 PIN：

```text
============================================================
  JFile v2 已启动
  本机访问: http://localhost:8080/
  局域网访问: http://192.168.1.10:8080/  (WLAN)
  配对 PIN: 123456   （新设备首次访问时输入）
============================================================
```

新设备打开地址、输入 PIN 完成配对后即可传文件、用剪贴板；本机访问免配对。

### Windows 新人指引（免黑框）

1. 安装 Java 17（JDK 或 JRE 均可），确保 `javaw.exe` 在 `PATH` 里或设置了 `JAVA_HOME`。
2. 把 `JFile-2.1.0.jar`、`start.bat`、`create-shortcut.bat` 放在同一个文件夹（建议 D 盘，如 `D:\MyProgramJFile\JFile`）。
3. 双击 `create-shortcut.bat` 生成桌面快捷方式（图标自动从 JAR 内提取）；之后双击桌面图标即可静默启动并自动打开浏览器。
4. 右下角托盘图标右键菜单：打开网页、显示扫码连接、打开数据目录、创建桌面快捷方式、退出。
5. 已经在运行时再次双击不会报错，只会打开已有实例的页面；端口被别的程序占用时会弹窗提示。
6. 日志在数据目录 `jfile-data/logs/jfile.log`（单文件 10MB、最多 5 份、总量 50MB 自动滚动）。

> 从旧版本升级：旧数据在用户主目录 `~/jfile-data` 的话，先退出旧版，
> 把整个 `jfile-data` 文件夹剪切到新 JAR 旁边再启动，索引、文件、设置都在里面；
> 顺序别反，先启动新版会生成空数据目录，看起来像文件丢了（其实还在旧位置）。

### 启动参数

| 参数 | 说明 |
|---|---|
| `--jfile.pin=123456` | 固定配对 PIN（默认每次启动随机生成） |
| `--jfile.auth-enabled=false` | 关闭鉴权（仅可信网络） |
| `--server.port=9000` | 修改端口 |
| `--jfile.data-dir=D:/jfile-data` | 修改数据目录（数据库与设置；默认程序旁 `./jfile-data`） |
| `--jfile.storage-dir=D:/JFileFiles` | 文件存放位置初始值（默认数据目录下 `blobs/`；设置面板迁移后以持久化设置为准） |
| `--jfile.max-file-size=5GB` | 单文件上限初始值（默认 2GB，设置面板可调，0 表示不限） |
| `--jfile.total-quota=20GB` | 总存储空间初始值（默认 10GB，设置面板可调，0 表示不限） |
| `--jfile.default-ttl=7d` | 文件默认存活时间（默认 7 天） |
| `--jfile.open-browser=false` | 启动后不自动打开浏览器（开机自启/服务器部署） |
| `--jfile.desktop-enabled=false` | 关闭桌面集成（托盘 + 自动打开浏览器） |

## 设计要点

- **内容寻址存储**：文件按 SHA-256 落盘到 `blobs/aa/bb/<hash>`，原始文件名只是元数据。
  路径穿越、同名覆盖从根源上不存在；相同内容只存一份（引用计数管理）。
- **单遍流式上传**：原始请求体边写临时文件边算哈希，256KB 缓冲、常量内存，
  写完原子移动进 blobs。下载走 `PathResource`，Spring MVC 自动支持 Range 断点续传。
- **SQLite 元数据**：文件条目、引用计数、TTL、剪贴板历史、配对会话、运行时配置，
  手写轻量 JDBC，无 ORM。数据库只存会话令牌的哈希。
- **安全模型**：PIN 配对 + HttpOnly 会话 Cookie + 失败限速；主机（localhost 回环）
  天然最高权限且不可撤销，设备权限管理永远仅主机；普通设备默认只能删自己传的
  文件 / 自己发的剪贴板，`can_delete_all`（删全部）与 `can_configure`（改设置）
  由主机逐台授予、收回立即生效。设备身份是公开 ID + 保密令牌（只存哈希），
  会话过期重新配对仍认回同一台设备并保留权限。预览白名单（图片/音视频/PDF/纯文本）
  + `nosniff` + CSP sandbox，HTML/SVG 强制下载；Host 白名单防 DNS 重绑定；
  全部写操作（含二维码令牌签发）需自定义请求头防 CSRF；错误响应不暴露本机路径。
- **容量防线**：单文件上限 + 总配额（含并发上传预留）+ TTL 过期自动清理 +
  孤儿临时文件/blob 定时清扫。

数据目录与文件存放位置拆分。数据目录默认在程序旁 `./jfile-data`（相对路径按 JAR 所在目录解析，
与启动时的工作目录无关；不再写进用户主目录）；文件存放位置默认是数据目录下的 `blobs/`，
可在设置面板迁移到任意绝对路径（不存在自动创建，复制校验后切换，
旧位置保留作备份，失败不切换）：

```text
jfile-data/       # 数据目录
├── blobs/        # 默认文件存放位置（内容寻址物理文件，可迁移）
├── tmp/          # 上传临时文件（.part）
└── jfile.db      # SQLite 元数据（文件索引、设置、设备权限）
```

> 从旧版本升级：旧数据在用户主目录 `~/jfile-data` 的话，把整个文件夹
> 挪到程序旁边（或用 `--jfile.data-dir` 指过去）即可，索引和文件都在里面。
> 旧版本上传的无主文件只有主机或有「删除全部」权限的设备能删。

## API 概览（/api/v2）

除配对接口外均需会话 Cookie（本机访问免配对）；写操作需带请求头 `X-JFile-Request: 1`。

| 方法与路径 | 说明 |
|---|---|
| `POST /auth/pair` | PIN 配对 `{pin, deviceName}`，下发会话 Cookie |
| `GET /auth/me` | 探测是否需要配对 / 当前设备 |
| `POST /auth/logout` | 注销会话 |
| `POST /files` | 上传：原始请求体 + 头 `X-File-Name`（UTF-8 百分号编码）、可选 `X-Ttl-Seconds` |
| `GET /files?limit=&offset=&q=` | 文件列表与配额占用 |
| `GET /files/{id}` | 文件元数据 |
| `GET /files/{id}/content?download=true` | 下载/预览（支持 Range） |
| `DELETE /files/{id}` | 删除文件 |
| `GET /clipboard?limit=20` | 最近剪贴板记录 |
| `POST /clipboard` | 发送文本 `{type:"text",content}` 或图片 `{type:"image",fileId}` |
| `DELETE /clipboard/{id}` / `DELETE /clipboard` | 删除单条 / 清空 |
| `GET /system/info` | 主机名、局域网地址（已过滤虚拟网卡）、配额占用 |
| `GET /events` | SSE 实时事件流（file.* / clipboard.*） |
| `GET/PUT /admin/config` | 设置：容量上限（0=不限）、默认 TTL、数据/存放目录（主机或 can_configure） |
| `POST /admin/storage-dir` | 迁移文件存放位置 `{path}`（主机或 can_configure） |
| `GET /admin/devices` | 设备列表与权限（仅主机） |
| `PATCH /admin/devices/{id}` | 授予/收回权限或改名（仅主机） |
| `POST /admin/devices/{id}/kick` | 踢下线，权限保留（仅主机） |
| `DELETE /admin/devices/{id}` | 忘记设备，权限一并清掉（仅主机） |

统一错误结构：`{"code": "QUOTA_EXCEEDED", "message": "存储配额不足..."}`。

## 技术栈

Java 17 · Spring Boot 3.2.5 · SQLite (sqlite-jdbc) · JUnit 5 · React 19 · TypeScript · Vite · Tailwind CSS

## 前端开发

前端源码在 `frontend/`（React + TypeScript + Vite + Tailwind CSS + lucide-react），
构建产物直接输出到 `src/main/resources/static/` 并随仓库提交，
所以只跑后端也能拿到完整界面；改前端时：

```bash
cd frontend
npm install
npm run dev    # 开发模式，/api 自动代理到 localhost:8080（需先启动后端）
npm run build  # 产物写入 ../src/main/resources/static，重新打包 JAR 即生效
```

一键启动脚本：Windows 双击 `start.bat`（`javaw` 静默启动、无黑框，托盘退出），
`create-shortcut.bat` 生成桌面快捷方式；Linux/macOS 运行 `./start.sh`，
没有 JAR 时会自动先 `mvn -DskipTests package`，启动参数透传（如 `./start.sh --jfile.pin=123456`）。

## 验证步骤

```bash
# 1. 后端编译与测试（52 个 JUnit 测试）
mvn clean package

# 2. 启动（控制台打印局域网地址与配对 PIN）
java -jar target/JFile-2.1.0.jar
# 或 ./start.sh / start.bat

# 3. 本机打开 http://localhost:8080 应免配对直接进主页；
#    手机连同一 Wi-Fi，扫页面右上角「扫码连接」二维码，输入 PIN 配对。
# 4. 传一个文件：观察进度/速率/ETA，另一台设备列表应经 SSE 实时刷新；
#    再传同一文件应提示秒传。剪贴板页 Ctrl+V 粘贴截图应自动上传并同步。
# 5. 上传 evil.html 后点击应强制下载而非在线打开（预览白名单生效）。
```

## License

[MIT](LICENSE) © 2026 mr-xiaying
