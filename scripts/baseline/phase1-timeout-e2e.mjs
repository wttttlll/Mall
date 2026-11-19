const base = process.env.E2E_BASE || 'http://127.0.0.1:18080'
const adminPassword = process.env.E2E_ADMIN_PASSWORD
if (!adminPassword) {
  console.error('E2E_ADMIN_PASSWORD is required')
  process.exit(2)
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
  const json = text ? JSON.parse(text) : null
  if (response.status !== expectedStatus) {
    throw new Error(`${method} ${path} expected ${expectedStatus}, got ${response.status}: ${text}`)
  }
  if (json && json.code !== 0 && expectedStatus < 400) {
    throw new Error(`${method} ${path} code=${json.code}: ${text}`)
  }
  return json
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const idem = (prefix) => `${prefix}-${Date.now()}-${Math.random().toString(16).slice(2)}`

const admin = await request('POST', '/api/v1/auth/login', {
  body: { username: 'admin', password: adminPassword }
})
const adminToken = admin.data.accessToken

const productList = await request('GET', '/api/v1/products?pageNum=1&pageSize=1')
const firstSpuId = productList.data.list[0].id
const productDetail = await request('GET', `/api/v1/products/${firstSpuId}`)
const skuId = productDetail.data.skus[0].id
const stockBefore = await request('GET', `/api/v1/admin/inventory/stocks/${skuId}`, { token: adminToken })
console.log('stock before:', stockBefore.data.availableStock, 'locked:', stockBefore.data.lockedStock)

const username = `timeout_${Date.now()}`
const user = await request('POST', '/api/v1/auth/register', {
  expectedStatus: 201,
  body: { username, password: 'Test@123456', nickname: 'Timeout E2E' }
})
const userToken = user.data.accessToken

const address = await request('POST', '/api/v1/users/me/addresses', {
  token: userToken,
  expectedStatus: 201,
  body: {
    receiverName: '超时验收',
    receiverPhone: '13800138000',
    province: '广东省',
    city: '深圳市',
    district: '南山区',
    detailAddress: '科技园 2 号',
    postalCode: '518000',
    isDefault: true
  }
})

await request('POST', '/api/v1/cart/items', {
  token: userToken,
  headers: { 'Idempotency-Key': idem('timeout-cart') },
  body: { skuId, quantity: 2 }
})
const order = await request('POST', '/api/v1/orders', {
  token: userToken,
  expectedStatus: 201,
  headers: { 'Idempotency-Key': idem('timeout-order') },
  body: { addressId: address.data.id }
})
const orderNo = order.data.orderNo
console.log('order created:', orderNo, order.data.status)

const stockLocked = await request('GET', `/api/v1/admin/inventory/stocks/${skuId}`, { token: adminToken })
console.log('stock locked:', stockLocked.data.availableStock, 'locked:', stockLocked.data.lockedStock)

let final = null
for (let i = 0; i < 20; i += 1) {
  await sleep(1000)
  const detail = await request('GET', `/api/v1/orders/${orderNo}`, { token: userToken })
  if (detail.data.status === 'CANCELLED') {
    final = detail.data
    break
  }
}
if (!final) throw new Error('order was not cancelled by timeout scheduler')
console.log('order after timeout:', final.status, 'cancelledAt:', final.cancelledAt)

const stockAfter = await request('GET', `/api/v1/admin/inventory/stocks/${skuId}`, { token: adminToken })
console.log('stock after:', stockAfter.data.availableStock, 'locked:', stockAfter.data.lockedStock)

if (stockAfter.data.availableStock !== stockBefore.data.availableStock) {
  throw new Error('available stock was not restored')
}
if (stockAfter.data.lockedStock !== stockBefore.data.lockedStock) {
  throw new Error('locked stock was not released')
}
console.log('TIMEOUT E2E PASS')
