export default [
  { path: '/', redirect: '/buyer/goods' },
  // 迭代5 A3-7：ACP complete 返回的 permalink_url 形如 https://<host>/orders/ORD-xxx，
  // 用这条路由接住，落到买家订单详情（详情页再引导去支付），避免直接外链 404。
  // 目标路由自带 requiresBuyerAuth，未登录会先跳登录并带回跳地址。
  {
    path: '/orders/:orderNo',
    // query 一并带到详情页（智能体可能在链接后挂 ?from=acp 之类的标记）
    redirect: to => ({
      path: `/buyer/orders/${encodeURIComponent(String(to.params.orderNo || ''))}`,
      query: to.query
    })
  },
  {
    path: '/buyer/goods',
    name: 'buyer-goods-list',
    component: () => import('@/views/buyer/GoodsList.vue')
  },
  {
    path: '/buyer/goods/detail/:id', // 注意这里改成了动态路由，多商品需要传ID
    name: 'buyer-goods-detail',
    component: () => import('@/views/buyer/GoodsDetail.vue')
  },
  {
    path: '/buyer/cart',
    name: 'buyer-cart',
    component: () => import('@/views/buyer/Cart.vue'),
    meta: { requiresBuyerAuth: true } // 购物车需登录（B.2-2）
  },
  {
    path: '/buyer/checkout',
    name: 'buyer-checkout',
    component: () => import('@/views/buyer/Checkout.vue'),
    meta: { requiresBuyerAuth: true } // 下单页：选收货地址 + 确认商品（C.2-02）
  },
  {
    path: '/buyer/pay/:orderNo',
    name: 'buyer-pay',
    component: () => import('@/views/buyer/Payment.vue'),
    meta: { requiresBuyerAuth: true } // 支付页：选渠道 + 倒计时 + 轮询支付结果（C.1）
  },
  {
    path: '/buyer/favorites',
    name: 'buyer-favorites',
    component: () => import('@/views/buyer/Favorites.vue'),
    meta: { requiresBuyerAuth: true } // 收藏需登录（B.2-1）
  },
  {
    // 迭代6 选题4：我的到货提醒（补货提醒列表与取消）
    path: '/buyer/stock-notifies',
    name: 'buyer-stock-notifies',
    component: () => import('@/views/buyer/StockNotifies.vue'),
    meta: { requiresBuyerAuth: true } // 到货提醒需登录
  },
  {
    path: '/buyer/login',
    name: 'buyer-login',
    component: () => import('@/views/buyer/Login.vue')
  },
  {
    path: '/buyer/register',
    name: 'buyer-register',
    component: () => import('@/views/buyer/Register.vue')
  },
  {
    path: '/buyer/orders',
    name: 'buyer-orders',
    component: () => import('@/views/buyer/MyOrders.vue'),
    meta: { requiresBuyerAuth: true } // 需要登录
  },
  {
    path: '/buyer/orders/:orderNo',
    name: 'buyer-order-detail',
    component: () => import('@/views/buyer/OrderDetail.vue'),
    meta: { requiresBuyerAuth: true } // 订单详情：地址快照 / 物流 / 确认收货 / 售后入口
  },
  {
    path: '/buyer/address',
    name: 'buyer-address',
    component: () => import('@/views/buyer/AddressList.vue'),
    meta: { requiresBuyerAuth: true } // 收货地址管理（C.2-01）
  },
  {
    path: '/buyer/after-sale/apply',
    name: 'buyer-after-sale-apply',
    component: () => import('@/views/buyer/AfterSaleApply.vue'),
    meta: { requiresBuyerAuth: true } // 发起售后申请（C.3-01）
  },
  {
    path: '/buyer/after-sales',
    name: 'buyer-after-sales',
    component: () => import('@/views/buyer/MyAfterSales.vue'),
    meta: { requiresBuyerAuth: true } // 我的售后单列表（C.3-02）
  },
  {
    path: '/buyer/after-sales/:afterSaleNo',
    name: 'buyer-after-sale-detail',
    component: () => import('@/views/buyer/AfterSaleDetail.vue'),
    meta: { requiresBuyerAuth: true } // 售后单详情 + 撤销（C.3-02 / C.3-07）
  }
]
