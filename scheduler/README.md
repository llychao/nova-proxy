# Nova 节点调度

独立 Worker `nova-nodes-clock-llychao` 的 Cron 在 worker.mjs 中定义。UTC `1 */2 * * *` 对应北京时间每天 00:01 至 22:01 的每个偶数小时。GitHub 同时保留原生定时，按两小时窗口串行去重，手动留空可强制执行。

修改后可在本仓库 Actions 配置 CLOUDFLARE_ACCOUNT_ID、CLOUDFLARE_API_TOKEN（Workers Scripts Write）和 NOVA_ACTIONS_TOKEN（仅本仓库 Actions 读写），手动运行部署工作流。无需公开域名。部署时先验证 GitHub 空跑权限，再上传 Worker 并回读 Cron。
