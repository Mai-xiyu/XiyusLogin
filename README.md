# XiyusLogin · Minecraft 1.21.2

仅构建 Fabric 和 NeoForge。Forge 无对应版本。分支名对应游戏正式版。只在独立服务端安装与版本、加载器匹配的一个 JAR，玩家无需安装模组。源码基于 [Gitee 706cec1](https://gitee.com/mai_xiyu/XiyusLogin/tree/706cec1113480399c0c48a6fb129737eb8c7da5d)，保留原仓库 LICENSE。

## 首次启动与语言

配置文件为 `config/xiyuslogin-common.toml`。首次进入的玩家如果没有管理员权限，不会消耗选择机会。首位完成身份验证的 4 级 OP 会收到可点击的聊天菜单。未选择就退出时，下一位在线且符合条件的 OP 可以继续设置。

```toml
# ASK 首次询问，SERVER 固定服务端语言，PACK 按客户端语言显示，三者互斥
mode = "ASK"
language = "zh_cn"
# GITHUB（非中国大陆平台）或 GITEE（中国大陆平台）
mirror = "GITHUB"
storage = "SQLITE"
enableIpSession = false
```

- SERVER 使用 `config/xiyuslogin/lang/zh_cn.json` 或 `en_us.json`。可修改文案和颜色，保留花括号占位符。首次生成中文文件时读取旧 `config/xiyuslogin-language.toml`。
- PACK 向玩家推送可选的原版语言资源包。拒绝时使用英语回退。资源包中的翻译独立于本地配置。使用 `python pack.py` 生成 ZIP，替换发布文件时同步更新 Settings 中的 SHA-1。
- [GitHub 发行版](https://github.com/Mai-xiyu/XiyusLogin/releases/tag/lang-v1) · [Gitee 发行版](https://gitee.com/mai_xiyu/xiyuslogin-lang/releases/tag/lang-v1)

## 管理

`/xiyuslogin config` 显示可点击的聊天组件，`/xiyuslogin config gui` 打开六行大箱子。点击语言会选中 SERVER，点击下载平台会选中 PACK。开关按钮显示点击后的目标值。也可直接执行以下命令。

```text
/xiyuslogin config language zh_cn|en_us
/xiyuslogin config mirror GITHUB|GITEE
/xiyuslogin config storage SQLITE|JSON|MYSQL
/xiyuslogin config protectUnauthenticatedPlayers true|false
/xiyuslogin config legalizeUnauthenticatedFloating true|false
/xiyuslogin config enableIpSession true|false
/xiyuslogin reload
```

文件编辑后可重载，别名及存储需重启。登录前视图由 `authViewMode` 指定，可选 INVENTORY_ONLY、FAKE_POSITION、FLAT_CHUNK、VOID_UNLOADED。密码长度、超时和自定义别名请在 TOML 中设置。避免将别名设成现有管理命令。

玩家使用 `/register <密码> <确认>`、`/login <密码>`，简写为 `/reg`、`/lg`。可用 `/psforget "原因" <新密码>` 提交重置请求。管理员用 `/xiyuslogin resetrequests` 查看并点击批准或拒绝。请通过独立渠道核验申请人。管理命令还包括 info、resetpassword、approve、reject、forceauth。使用 /xiyuslogin forceauth <玩家> 放行在线玩家。执行者必须是拥有 4 级权限的控制台，或已通过认证且未被冻结的 4 级 OP。

## 存储迁移

停服并备份世界、配置和数据库。首次启动会导入世界目录中的 xiyus_player_data.json 和 xiyus_password_reset_requests.json。旧文件保留，旧重置文件可能含明文，应在确认迁移后妥善隔离。旧盐值 SHA-256 记录在成功登录后升级为 PBKDF2-HMAC-SHA256（60 万次），新申请仅保存密码哈希。IP 会话默认关闭，4 级 OP 不通过 IP 恢复。避免在共享出口或代理环境开启 IP 会话。其他模组和代理可能记录命令，请勿使用其他服务的密码。

- SQLite 默认写入世界目录的 `xiyuslogin.db`，JSON 写入 `xiyuslogin-accounts.json`。
- MySQL 使用独立空库，设置 `mysqlUrl`、`mysqlUser` 和服务进程的 `XIYUSLOGIN_MYSQL_PASSWORD` 环境变量。默认 URL 为 `jdbc:mysql://localhost:3306/xiyuslogin?sslMode=VERIFY_IDENTITY`。账号需具备建表、查询、插入和更新权限。离开 MySQL 时保留旧连接配置直到迁移完成。
- 更改 storage 后重启。账号和待审请求按一个带来源标识和修订号的快照保存。SQL 表 `xiyuslogin_accounts` 使用固定主键。相同快照跳过写入，切回旧后端时只更新同源的旧版本。回读校验后才原子替换世界目录中的 `xiyuslogin-store.json`。勿删除标记或让多服共用数据库。来源不一致或当前存储缺失时停止启动。
- 面向单服使用。密码计算和存储写入在服务端线程执行，整库快照写入量随账号数量增长。大服上线前请在副本上测量登录延迟。

## 构建与验证

使用 JDK 21 和 Gradle Wrapper。构建加载器列表见 gradle.properties。产物在各子项目 build/libs，选择不带 -dev 的 JAR。

```sh
./gradlew build
./gradlew -Pplatforms=fabric :fabric:gameTest
python pack.py
```

GameTest 使用 Fabric Loader 启动原版 GameTestServer，工作目录在 fabric/build 下。它覆盖共享的认证和迁移逻辑、命令注入、语言模式、点击组件、菜单限制和模拟玩家的进服、认证、放行、退出流程。要额外测试 MySQL，提供专用空测试库的 XIYUSLOGIN_TEST_MYSQL_URL、XIYUSLOGIN_TEST_MYSQL_USER 和 XIYUSLOGIN_MYSQL_PASSWORD。测试会写入该库。GameTest 不覆盖真实客户端交互、网络下载和其他加载器启动。
