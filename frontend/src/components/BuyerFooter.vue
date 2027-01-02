<template>
  <!-- 全站统一页脚：版权 + ICP 备案号 + 公安联网备案号 -->
  <footer class="footer">
    <div class="footer-inner">
      <span>© 2026 ShopMall. All Rights Reserved.</span>
      <!-- ICP 备案号：工信部要求网站底部展示并链接到备案管理系统 -->
      <a
        class="beian-link"
        href="https://beian.miit.gov.cn/"
        target="_blank"
        rel="noopener noreferrer"
      >浙ICP备2026117594号-1</a>
      <!-- 公安联网备案号：按要求在网站底部展示并链接到全国互联网安全管理服务平台 -->
      <a
        class="beian-link"
        href="https://beian.mps.gov.cn/#/query/webSearch?code=33011302001761"
        target="_blank"
        rel="noopener noreferrer"
      >浙公网安备33011302001761号</a>
    </div>
  </footer>
</template>

<style scoped>
.footer {
  /* 固定撑满整行：登录/注册页父容器是 align-items:center 的纵向 flex，不加 width 会被收缩成中间一块黑条 */
  width: 100%;
  box-sizing: border-box;
  background: #1a1a1a;
  color: #666;
  text-align: center;
  padding: 30px 0;
  font-size: 13px;
  margin-top: auto;
}
.beian-link {
  display: block;
  margin-top: 8px;
  color: #666;
  text-decoration: none;
}
.beian-link:hover {
  color: #999;
  text-decoration: underline;
}
</style>
