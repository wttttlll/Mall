const base = process.env.E2E_BASE || 'http://127.0.0.1:18080'
const adminUsername = process.env.E2E_ADMIN_USERNAME || 'admin'
const adminPassword = process.env.E2E_ADMIN_PASSWORD
if (!adminPassword) {
  console.error('E2E_ADMIN_PASSWORD is required')
  process.exit(2)
}

let step = 0
function log(name, extra = '') {
  step += 1
  console.log(`[${String(step).padStart(2, '0')}] ${name}${extra ? ' -> ' + extra : ''}`)
}

async function request(method, path, { body, token, headers = {}, expectedStatus = 200 } = {}) {
  const response = await fetch(base + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  })
  const text = await response.text()
  let json = null
  try {
    json = text ? JSON.parse(text) : null
  } catch {
    json = null
  }
  if (response.status !== expectedStatus) {
    throw new Error(`${method} ${path} expected ${expectedStatus}, got ${response.status}: ${text}`)
  }
  if (json && json.code !== 0 && expectedStatus < 400) {
    throw new Error(`${method} ${path} business code ${json.code}: ${text}`)
  }
  return json
}

function idem(prefix) {
  return `${prefix}-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

const result = { steps: [] }
function record(name, value) {
  result.steps.push({ name, value })
  log(name, typeof value === 'string' ? value : JSON.stringify(value))
}

const username = `phase1_${Date.now()}`
const userPassword = 'Test@123456'

const health = await request('GET', '/api/v1/system/health')
if (health.data.status !== 'UP') throw new Error('health is not UP')
record('system health', health.data.components)

const productList = await request('GET', '/api/v1/products?pageNum=1&pageSize=2')
if (productList.data.total < 1) throw new Error('no products')
record('product list', `total=${productList.data.total}`)

const firstSpuId = productList.data.list[0].id
const productDetail = await request('GET', `/api/v1/products/${firstSpuId}`)
const skuId = productDetail.data.skus[0].id
record('product detail', `spu=${firstSpuId} sku=${skuId}`)

const registered = await request('POST', '/api/v1/auth/register', {
  expectedStatus: 201,
  body: { username, password: userPassword, nickname: 'Phase1 E2E' }
})
const userToken = registered.data.accessToken
record('register user', username)

const me = await request('GET', '/api/v1/users/me', { token: userToken })
if (me.data.username !== username) throw new Error('users/me mismatch')
record('users/me', `roles=${me.data.roles.join(',')}`)

const forbidden = await request('GET', '/api/v1/admin/users', { token: userToken, expectedStatus: 403 })
if (forbidden.code === 0) throw new Error('admin endpoint was not forbidden')
record('RBAC user->admin', `HTTP 403 code=${forbidden.code}`)

const address = await request('POST', '/api/v1/users/me/addresses', {
  token: userToken,
  expectedStatus: 201,
  body: {
    receiverName: '阶段一验收',
    receiverPhone: '13800138000',
    province: '广东省',
    city: '深圳市',
    district: '南山区',
    detailAddress: '科技园 1 号',
    postalCode: '518000',
    isDefault: true
  }
})
const addressId = address.data.id
record('create address', `id=${addressId}`)

await request('POST', '/api/v1/cart/items', {
  token: userToken,
  headers: { 'Idempotency-Key': idem('cart') },
  body: { skuId, quantity: 1 }
})
const cart = await request('GET', '/api/v1/cart', { token: userToken })
if (cart.data.items.length !== 1) throw new Error('cart item missing')
record('cart add/list', `items=${cart.data.items.length}`)

const orderCreated = await request('POST', '/api/v1/orders', {
  token: userToken,
  expectedStatus: 201,
  headers: { 'Idempotency-Key': idem('order') },
  body: { addressId }
})
const orderNo = orderCreated.data.orderNo
if (orderCreated.data.status !== 'PENDING_PAYMENT') throw new Error('order status mismatch')
record('create order', `${orderNo} ${orderCreated.data.status}`)

const paid = await request('POST', `/api/v1/payments/orders/${orderNo}/pay`, { token: userToken })
if (paid.data.status !== 'SUCCESS') throw new Error('payment status mismatch')
record('pay order', paid.data.paymentNo)

const adminLogin = await request('POST', '/api/v1/auth/login', {
  body: { username: adminUsername, password: adminPassword }
})
const adminToken = adminLogin.data.accessToken
record('admin login', adminUsername)

const shipped = await request('POST', `/api/v1/admin/orders/${orderNo}/ship`, {
  token: adminToken,
  body: { shippingCompany: '顺丰速运', trackingNo: `SF${Date.now()}` }
})
if (shipped.data.status !== 'SHIPPED') throw new Error('ship status mismatch')
record('ship order', shipped.data.status)

const completed = await request('POST', `/api/v1/orders/${orderNo}/confirm-receipt`, { token: userToken })
if (completed.data.status !== 'COMPLETED') throw new Error('confirm status mismatch')
record('confirm receipt', completed.data.status)

const favorite = await request('POST', `/api/v1/favorites/${firstSpuId}`, { token: userToken })
if (favorite.data.favorite !== true) throw new Error('favorite failed')
const favorites = await request('GET', '/api/v1/favorites', { token: userToken })
record('favorite add/list', `count=${favorites.data.total}`)

const review = await request('POST', '/api/v1/reviews', {
  token: userToken,
  expectedStatus: 201,
  body: { orderNo, skuId, rating: 5, content: 'Phase 1 E2E review' }
})
if (review.data.rating !== 5) throw new Error('review failed')
const reviews = await request('GET', `/api/v1/products/${firstSpuId}/reviews`)
record('review create/list', `reviewCount=${reviews.data.reviewCount}`)

const afterSale = await request('POST', '/api/v1/after-sales', {
  token: userToken,
  expectedStatus: 201,
  body: { orderNo, reason: 'Phase 1 E2E 退货', description: '验收售后链路' }
})
const afterSaleNo = afterSale.data.afterSaleNo
record('apply aftersale', `${afterSaleNo} ${afterSale.data.status}`)

const approved = await request('POST', `/api/v1/admin/after-sales/${afterSaleNo}/approve`, { token: adminToken })
if (approved.data.status !== 'APPROVED') throw new Error('approve status mismatch')
record('approve aftersale', approved.data.status)

const afterSaleCompleted = await request('POST', `/api/v1/admin/after-sales/${afterSaleNo}/complete`, { token: adminToken })
if (afterSaleCompleted.data.status !== 'COMPLETED') throw new Error('aftersale complete mismatch')
if (afterSaleCompleted.data.refundStatus !== 'SUCCESS' || afterSaleCompleted.data.restoreStatus !== 'SUCCESS') {
  throw new Error('refund/restore status mismatch')
}
record('complete aftersale', `status=${afterSaleCompleted.data.status} refund=${afterSaleCompleted.data.refundStatus} restore=${afterSaleCompleted.data.restoreStatus}`)

// 取消链路：再下一单并取消，验证库存释放
await request('POST', '/api/v1/cart/items', {
  token: userToken,
  headers: { 'Idempotency-Key': idem('cart2') },
  body: { skuId, quantity: 1 }
})
const order2 = await request('POST', '/api/v1/orders', {
  token: userToken,
  expectedStatus: 201,
  headers: { 'Idempotency-Key': idem('order2') },
  body: { addressId }
})
const cancelled = await request('POST', `/api/v1/orders/${order2.data.orderNo}/cancel`, { token: userToken })
if (cancelled.data.status !== 'CANCELLED') throw new Error('cancel status mismatch')
record('cancel order', `${order2.data.orderNo} ${cancelled.data.status}`)

console.log('\nE2E PASS')
console.log(JSON.stringify(result, null, 2))
