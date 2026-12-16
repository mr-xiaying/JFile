# JFile

局域网零配置极速闪传 + 跨端实时剪贴板 + 临时云盘。
单个 JAR 一键启动，手机/电脑浏览器打开即用，无需安装客户端、无需注册账号。

## 快速开始

```bash
mvn clean package
java -jar target/JFile-2.0.0-SNAPSHOT.jar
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

### 启动参数

| 参数 | 说明 |
|---|---|
| `--jfile.pin=123456` | 固定配对 PIN（默认每次启动随机生成） |
| `--jfile.auth-enabled=false` | 关闭鉴权（仅可信网络） |
| `--server.port=9000` | 修改端口 |
| `--jfile.data-dir=D:/jfile-data` | 修改数据目录 |
| `--jfile.max-file-size=5GB` | 单文件上限（默认 2GB） |
| `--jfile.total-quota=20GB` | 总配额（默认 10GB） |
| `--jfile.default-ttl=7d` | 文件默认存活时间（默认 7 天） |

## 设计要点

- **内容寻址存储**：文件按 SHA-256 落盘到 `blobs/aa/bb/<hash>`，原始文件名只是元数据。
  路径穿越、同名覆盖从根源上不存在；相同内容只存一份（引用计数管理）。
- **单遍流式上传**：原始请求体边写临时文件边算哈希，256KB 缓冲、常量内存，
  写完原子移动进 blobs。下载走 `PathResource`，Spring MVC 自动支持 Range 断点续传。
- **SQLite 元数据**：文件条目、引用计数、TTL、剪贴板历史、配对会话、运行时配置，
  手写轻量 JDBC，无 ORM。数据库只存会话令牌的哈希。
- **安全模型**：PIN 配对 + HttpOnly 会话 Cookie + 失败限速；管理接口仅 localhost；
  预览白名单（图片/音视频/PDF/纯文本）+ `nosniff` + CSP sandbox，HTML/SVG 强制下载；
  Host 白名单防 DNS 重绑定；错误响应不暴露本机路径。
- **容量防线**：单文件上限 + 总配额（含并发上传预留）+ TTL 过期自动清理 +
  孤儿临时文件/blob 定时清扫。

数据目录布局：

```text
jfile-data/
├── blobs/        # 内容寻址的物理文件
├── tmp/          # 上传临时文件（.part）
└── jfile.db      # SQLite 元数据
```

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
| `GET/PUT /admin/config` | 运行时配置（仅 localhost） |

统一错误结构：`{"code": "QUOTA_EXCEEDED", "message": "存储配额不足..."}`。

## 技术栈

Java 17 · Spring Boot 3.2.5 · SQLite (sqlite-jdbc) · JUnit 5
