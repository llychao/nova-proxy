# Nova 代理

一个轻量的 Android 全局代理 App：VpnService + 预编译的 Xray core（libv2ray.aar），不依赖 Gradle，APK 约 12 MB。

## 功能

- 点击「更新订阅」打开弹窗。预设有 Nova 每日 Top9、Nova 候选池、OpenProxyList 和 V2RayAggregator 大型合集。也可输入自定义地址，成功更新后保存。取消或更新失败时保留原节点列表。
- 内置公开订阅和在线备选优先使用已连接的 Nova 代理，单独开启 GitHub 加速时优先使用优选 IP。失败后尝试原地址、ghproxy.net 和 gh-proxy.com。第三方镜像可能有缓存。自定义订阅保持原有网络路径，不自动交给镜像。
- 首页卡片区分未连接、仅 GitHub 加速、代理连接。代理连接时卡片显示实际使用的节点，列表中另选节点将在下次连接时生效。
- 内置每日 Top9 的构建时快照，首次打开就能用。
- 点“备选节点”可选择：① 直接拉取 `main/assets/nodes.txt` 的远程 Top9 立即使用；② 拉取 `candidates.txt` 后在手机本地真实测速选最快 9 个；③ 使用 APK 内置兜底节点。
- 节点列表选择，支持 `vless / vmess / trojan / shadowsocks`，支持 TCP、WebSocket、gRPC，TLS / Reality、SNI、flow、指纹等常见参数。
- 标题栏「自动测速」：先用 TCP 端口预检快速排除不可达节点，再通过 Xray 对通过预检的节点发起真实代理请求测延迟；并发 16 线程，最多等待 18 秒，列表按真实延迟排序并自动选中最快的可用节点。
- 点节点标题栏右侧的「一键清空」可直接清空当前列表。重启后列表仍为空，正在使用的代理保持连接。已保存的手动节点可通过「手动添加 → 一键导入」恢复。
- 节点列表每行右侧有「×」删除按钮：点击后弹出深色确认弹窗（显示节点名、协议/地址信息），确认后从当前列表删除；若该节点属于手动保存的节点，也会同步从手动节点库删除；当前正在连接的节点禁止删除，需先断开。
- 支持手动添加节点：点“手动添加”粘贴一条或多条节点链接（`vless://`、`vmess://`、`trojan://`、`ss://`）或 Base64 节点文本；添加的节点会单独保存，弹窗内点“一键导入”可在更新订阅重置列表后重新加入。
- 连接后通过 VpnService 接管全部 IPv4 流量（`0.0.0.0/0`），DNS 走 `1.1.1.1 / 8.8.8.8`，Xray core 以 TUN 入站运行。
- 本应用自身被排除在 VPN 之外，Xray 出站和订阅更新不会回环。
- UDP 走 Xray 代理，不需要额外的 tun2socks；不依赖 geoip.dat / geosite.dat。
- GitHub 加速（内置 gh-accel 能力）：
  - 未连接 Nova 时，状态卡右下角「GitHub 加速」可独立开启仅 DNS 的 GitHub 加速 VPN（效果同 gh-accel），再点可停止；
  - 连接 Nova 后该按钮置灰，状态卡下方出现「GitHub 加速」开关：开启时 GitHub 相关域名走直连并使用 gh-accel 的 DoH 优选 IP，其他流量继续走代理节点；关闭时全部流量走代理节点；
  - 代理模式通过本机 DNS 服务动态读取与独立模式共用的 IP 池。缓存满 5 分钟后，下次查询触发后台重测，全部 TLS 探测失败时 30 秒后可重试。IP 更新无需重启 VPN，已有连接不会自动迁移。直连取决于 Xray 能否识别 GitHub 域名，无法识别的公网 IP 默认走代理。
  - 每次手动连接 Nova 时自动开启 GitHub 加速。连接期间关闭开关只对本次连接生效，切换时沿用当前连接节点。独立加速等 VPN 接口关闭后才提示停止。
  - 切换开关会自动重启当前 VPN 使配置生效；两种 VPN 模式互斥，避免 Android 只允许一个 VpnService 导致冲突。


## 自动更新节点（main 分支）

- 仓库：`https://github.com/llychao/nova-proxy`
- GitHub Actions 每天北京时间 08:00 拉取公开订阅、TCP 预检并用 Xray 真实测速，直接更新 `main` 分支的：
  - `assets/nodes.txt`：按稳定性评分选出的 9 个节点，也是 APK 的初始默认节点；
  - `assets/candidates.txt`：最多 240 个多样化候选节点；“备选节点 → 候选池本地测速”会拉取它，在手机本地测速后选最快 9 个；
  - `assets/nodes-meta.json`：更新时间、测速统计、Top9 摘要和最近 7 个北京时间自然日的复测记录。脚本会读取它，App 不依赖它。
  - `nodes-history/nodesYYYYMMDD.txt`：覆盖前的旧节点备份，只保留最近 3 个日期文件；同一天多次运行会覆盖同一日期文件。
- `assets/backup_nodes.txt`：APK 内置的最后兜底节点。
- App 在线更新地址：`https://raw.githubusercontent.com/llychao/nova-proxy/main/assets/candidates.txt`（App 内带 ghproxy 镜像兜底）。

### 移动数据下怎样选节点

关闭 Wi-Fi，在实际使用的移动网络上点「备选节点 → 候选池本地测速」。远程 Top9 反映 GitHub 运行器的网络情况，换运营商或切换 Wi-Fi 后可以重新本地测速。

1. 各订阅源轮流取样，定时任务先用 Xray 请求 Google 204，按协议、来源和网段选最多 400 个节点重连复测。连续两轮 Google 都返回 204 才能进入候选池。候选池还要求 Cloudflare 204 成功，已测下载失败的节点也会剔除，不补单站节点。
2. 默认 Top9 还必须通过 Cloudflare 204。脚本从双站成功的节点中抽取最多 90 个，各下载 256 KiB，要求 5 秒内完整收到数据。下载速度包含连接耗时，只反映运行器的小文件下载体验。少于 9 个合格节点时整批保留旧文件。
3. 排序考虑延迟、两次 Google 测速的波动、下载耗时和近 7 天双站复测成功率。只统计已发布批次中的实际复测，同一天以最后一次观察为准。未测试的日期不计失败。历史记录用去掉备注的链接摘要标识节点。
4. 每轮在距最佳分数 1000 分内优先选择新入口网段、同 ASN 少于 2 个、同协议少于 4 个、同来源少于 3 个的节点，缺少替代时放宽。脚本下载 [IPtoASN](https://iptoasn.com/) 数据表在本地匹配入口 IP，数据表不可用时跳过 ASN 和国家。注册地不能代表出口位置或手机运营商线路。

## 安装与使用

1. 安装 `NovaProxy-v1.0.34.apk`（仅 `arm64-v8a`，Android 7.0+）。
2. 首次打开会自动载入内置节点（备选节点已更新为最新实测可用节点）。
3. 点「更新订阅」，在弹窗选择订阅源或输入 HTTP(S) 地址，点「确认更新」。成功后会替换当前列表，不会切换正在使用的节点。
4. 选一个节点，点“连接”，系统弹出 VPN 授权时允许。
5. 连接成功后通知栏会出现 Nova 代理，回到 App 内点“断开”即可停止 VPN。
6. 连接后可点“测试连接”：经内置本地代理访问 Google 204 并显示延迟和出口 IP。
7. 如果内置 v2rayfree 快照慢，点“备选节点”：可直接用“远程 Top9”（cron 每天更新，秒开），或选“候选池本地测速”在当前手机网络里再筛一遍（较慢但更准）。
8. 手上已有节点时，点“手动添加”粘贴节点链接或 Base64 节点文本，会加入当前节点列表并单独保存；更新订阅重置列表后，再打开弹窗点“一键导入”即可恢复这些手动节点。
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
# 产物: build/NovaProxy-v1.0.34.apk
```

依赖：`/root/android-sdk` 的 aapt / javac / d8 / zipalign / apksigner，`libs/v2ray-classes.jar` 与 `libs/libgojni.so`（来自 AndroidLibXrayLite v26.12.22 的 libv2ray.aar，Xray core 26.12.22）。

## 致谢

- Xray-core（MPL-2.0）
- AndroidLibXrayLite / v2rayNG（GPL-3.0 系）
- free-nodes/v2rayfree 节点订阅

分发或修改时请遵守上游组件的许可证。

### 标签自动发布

在含有发布工作流的提交上新建并推送正式版本标签（例如 `git tag v1.0.35 && git push origin v1.0.35`）。普通提交、每日节点更新和预发布标签不会触发。请只给可信提交打标签。

- 首次使用前，仓库 Actions Secrets 需配置 `NOVA_KEYSTORE_BASE64`（原 PKCS#12 签名文件的单行 Base64）和 `NOVA_KEYSTORE_PASSWORD`（原密码）。缺少密钥或签名与 v1.0.34 不一致时停止发布。
- 标签格式为 v主版本.次版本.补丁，主版本 1–999，其余 0–999，无前导零。构建时临时写入 versionName 和 versionCode（主版本 × 1000000 + 次版本 × 1000 + 补丁），不回写 main。请递增版本以便覆盖安装。
- 工作流验证签名后创建 GitHub Release，附带 APK、SHA-256 和自动生成的更新说明。若配置缺失，补齐后在 Actions 重跑失败任务即可。
