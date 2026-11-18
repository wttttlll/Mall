import fs from 'node:fs'
import { isDeepStrictEqual } from 'node:util'

const beforePath = process.argv[2]
const afterPath = process.argv[3]
if (!beforePath || !afterPath) {
  console.error('usage: node compare-openapi.mjs <before.json> <after.json>')
  process.exit(2)
}

const before = JSON.parse(fs.readFileSync(beforePath, 'utf8'))
const after = JSON.parse(fs.readFileSync(afterPath, 'utf8'))

function sort(value) {
  if (Array.isArray(value)) return value.map(sort)
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.keys(value)
        .filter((key) => key !== 'operationId')
        .sort()
        .map((key) => [key, sort(value[key])])
    )
  }
  return value
}

function normalize(doc) {
  const copy = structuredClone(doc)
  // 非业务差异：服务器地址、文档版本、生成器信息
  delete copy.servers
  delete copy.info
  return sort(copy)
}

function diffPaths(a, b) {
  const ap = a.paths || {}
  const bp = b.paths || {}
  const added = Object.keys(bp).filter((p) => !ap[p]).sort()
  const removed = Object.keys(ap).filter((p) => !bp[p]).sort()
  const changed = []
  for (const path of Object.keys(ap).filter((p) => bp[p]).sort()) {
    const am = Object.keys(ap[path]).sort()
    const bm = Object.keys(bp[path]).sort()
    for (const method of am.filter((m) => bm.includes(m))) {
      if (!isDeepStrictEqual(sort(ap[path][method]), sort(bp[path][method]))) {
        changed.push(`${method.toUpperCase()} ${path}`)
      }
    }
    for (const method of bm.filter((m) => !am.includes(m))) changed.push(`+ ${method.toUpperCase()} ${path}`)
    for (const method of am.filter((m) => !bm.includes(m))) changed.push(`- ${method.toUpperCase()} ${path}`)
  }
  return { added, removed, changed }
}

const beforeNorm = normalize(before)
const afterNorm = normalize(after)
const pathDiff = diffPaths(beforeNorm, afterNorm)
const schemasEqual = isDeepStrictEqual(beforeNorm.components?.schemas || {}, afterNorm.components?.schemas || {})

console.log(`before paths: ${Object.keys(before.paths || {}).length}`)
console.log(`after  paths: ${Object.keys(after.paths || {}).length}`)
console.log(`added paths: ${pathDiff.added.length}`)
for (const p of pathDiff.added) console.log(`  + ${p}`)
console.log(`removed paths: ${pathDiff.removed.length}`)
for (const p of pathDiff.removed) console.log(`  - ${p}`)
console.log(`changed operations: ${pathDiff.changed.length}`)
for (const p of pathDiff.changed) console.log(`  ~ ${p}`)
console.log(`components.schemas equal: ${schemasEqual}`)

const ok = pathDiff.added.length === 0
  && pathDiff.removed.length === 0
  && pathDiff.changed.length === 0
  && schemasEqual
process.exit(ok ? 0 : 1)
