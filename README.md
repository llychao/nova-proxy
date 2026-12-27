# Nova 代理

一个轻量的 Android 全局代理 App：VpnService + 预编译的 Xray core（libv2ray.aar），不依赖 Gradle，APK 约 12 MB。

## 功能

- 导入订阅：默认用 GitHub API 读取 `free-nodes/v2rayfree` 的 `sub`（避免 raw.githubusercontent 被阻断），也支持直接粘贴普通订阅链接（base64 或明文节点）。
- 内置一份 v2rayfree 节点快照，首次打开就能用。
- 点“更新备选”从 `cron-nodes` 分支拉取每日工作流产出的候选节点池（约 150 个），再在手机本地用 Xray 真实测速，自动保留本地可用的最快 9 个；若在线或本地全部不可用，回退到 APK 内置备选节点。
- 节点列表选择，支持 `vless / vmess / trojan / shadowsocks`，支持 TCP、WebSocket、gRPC，TLS / Reality、SNI、flow、指纹等常见参数。
- 标题栏「自动测速」：先用 TCP 端口预检快速排除不可达节点，再通过 Xray 对通过预检的节点发起真实代理请求测延迟；并发 16 线程，最多等待 18 秒，列表按真实延迟排序并自动选中最快的可用节点。
- 支持手动添加节点：点“手动添加”粘贴一条或多条节点链接（`vless://`、`vmess://`、`trojan://`、`ss://`），也可以直接粘贴 base64 节点列表。
- 连接后通过 VpnService 接管全部 IPv4 流量（`0.0.0.0/0`），DNS 走 `1.1.1.1 / 8.8.8.8`，Xray core 以 TUN 入站运行。
- 本应用自身被排除在 VPN 之外，Xray 出站和订阅更新不会回环。
- UDP 走 Xray 代理，不需要额外的 tun2socks；不依赖 geoip.dat / geosite.dat。


## 自动更新节点分支（cron-nodes）

- 仓库：`https://github.com/llychao/nova-proxy`
- `main`：App 源码与说明。
- `cron-nodes`：每日自动筛选节点的专用分支，GitHub Actions 每天北京时间 04:00 拉取公开订阅、TCP 预检并用 Xray 真实测速，把最快的 9 个节点写入 `nodes.txt`，同时写入约 150 个多样化候选节点到 `candidates.txt`，以及 `nodes-meta.json` 并自动提交。
- GitHub Actions 的定时任务只从默认分支 `main` 中的 workflow 触发；任务会 checkout `cron-nodes`、运行筛选并把结果提交回 `cron-nodes`。
- **请勿删除 `cron-nodes` 分支**（也不要改名），否则每日自动更新和 App 的“更新备选”按钮都会失效；如必须删除，请同步修改 `.github/workflows/update-nodes.yml` 和 App 中的 `BACKUP_NODES_RAW` 地址。
- App 在线更新地址：`https://raw.githubusercontent.com/llychao/nova-proxy/cron-nodes/nodes.txt`（App 内带 ghproxy 镜像兜底）。

## 安装与使用

1. 安装 `NovaProxy-v1.0.16.apk`（仅 `arm64-v8a`，Android 7.0+）。
2. 首次打开会自动载入内置节点（备选节点已更新为最新实测可用节点）。
3. 可点“更新订阅”拉取最新节点；也可以把订阅地址换成自己的（例如付费机场订阅），然后点更新。
4. 选一个节点，点“连接”，系统弹出 VPN 授权时允许。
5. 连接成功后通知栏会出现 Nova 代理，回到 App 内点“断开”即可停止 VPN。
6. 连接后可点“测试连接”：经内置本地代理访问 Google 204 并显示延迟和出口 IP。
7. 如果内置 v2rayfree 快照慢，点“更新备选”：会先拉取在线候选节点池，然后在本地测速筛选出可用最快节点（需要约十几秒）。
8. 手上已有节点时，点“手动添加”把链接粘贴进去即可加入列表，添加后会保存。
9. 节点多时可以点标题栏「自动测速」，等待测试完成后会自动选中最快节点；若 VPN 已连接，需要断开重连才会切换到新节点。

## 注意事项

- 内置的是公开免费节点，只适合临时使用：速度、稳定性不可保证，**无法保证 IP 纯净**。需要 ChatGPT / Claude / Codex 等对 IP 风控敏感的服务，建议在“订阅地址”里填入自备的可信订阅。
- 目前不支持 Hysteria2（v2rayfree 订阅里的 hy2 节点会被跳过），只支持 Xray core 能处理的 vless/vmess/trojan/ss。
- 不支持 IPv6 路由；当前只接管 IPv4 全流量。
- 启动 VPN 时若节点配置无效，会直接提示启动失败，不会留在假连接状态。
- 启动性能：首帧先渲染界面，节点读取与解析移到首帧后的后台线程；节点列表复用 ViewHolder，滚动不再反复创建视图；深色启动主题避免启动白闪。

## 构建

```bash
cd nova-proxy
bash build.sh
# 产物: build/NovaProxy-v1.0.16.apk
```

依赖：`/root/android-sdk` 的 aapt / javac / d8 / zipalign / apksigner，`libs/v2ray-classes.jar` 与 `libs/libgojni.so`（来自 AndroidLibXrayLite v26.12.22 的 libv2ray.aar，Xray core 26.12.22）。

## 致谢

- Xray-core（MPL-2.0）
- AndroidLibXrayLite / v2rayNG（GPL-3.0 系）
- free-nodes/v2rayfree 节点订阅

分发或修改时请遵守上游组件的许可证。
