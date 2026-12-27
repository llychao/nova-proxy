package com.dsh.novaproxy;

/** Service state is independent of the selection for the next connection. */
final class ConnectionCard {
    final String title;
    final String badge;
    final String description;
    final ProxyConfig.Node node;

    ConnectionCard(boolean proxy, boolean standalone, boolean accelerated, String activeLink) {
        node = proxy && activeLink != null ? ProxyConfig.parseNode(activeLink) : null;
        if (proxy) {
            title = "代理已连接";
            badge = accelerated ? "代理 + GitHub" : "代理";
            description = accelerated ? "GitHub 优先直连，其他网站走代理" : "GitHub 随代理节点访问";
        } else if (standalone) {
            title = "GitHub 加速中";
            badge = "仅 DNS";
            description = "仅优化 GitHub 域名解析";
        } else {
            title = "未连接";
            badge = "待机";
            description = "选择节点后点击「连接」";
        }
    }
}
