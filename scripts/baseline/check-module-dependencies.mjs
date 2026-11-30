import fs from 'node:fs'

const modules = [
  { artifact: 'mall-common-core', pom: 'mall-common/mall-common-core/pom.xml', type: 'common' },
  { artifact: 'mall-common-web', pom: 'mall-common/mall-common-web/pom.xml', type: 'common' },
  { artifact: 'mall-api-user', pom: 'mall-api/mall-api-user/pom.xml', type: 'api' },
  { artifact: 'mall-api-product', pom: 'mall-api/mall-api-product/pom.xml', type: 'api' },
  { artifact: 'mall-api-inventory', pom: 'mall-api/mall-api-inventory/pom.xml', type: 'api' },
  { artifact: 'mall-api-trade', pom: 'mall-api/mall-api-trade/pom.xml', type: 'api' },
  { artifact: 'mall-api-payment', pom: 'mall-api/mall-api-payment/pom.xml', type: 'api' },
  { artifact: 'mall-user', pom: 'mall-user/pom.xml', type: 'business' },
  { artifact: 'mall-product', pom: 'mall-product/pom.xml', type: 'business' },
  { artifact: 'mall-inventory', pom: 'mall-inventory/pom.xml', type: 'business' },
  { artifact: 'mall-trade', pom: 'mall-trade/pom.xml', type: 'business' },
  { artifact: 'mall-payment', pom: 'mall-payment/pom.xml', type: 'business' },
  { artifact: 'mall-aftersale', pom: 'mall-aftersale/pom.xml', type: 'business' },
  { artifact: 'mall-content', pom: 'mall-content/pom.xml', type: 'business' },
  { artifact: 'mall-gateway', pom: 'mall-gateway/pom.xml', type: 'gateway' },
  { artifact: 'mall-app', pom: 'mall-app/pom.xml', type: 'app' }
]

const graph = new Map()
for (const module of modules) {
  const xml = fs.readFileSync(module.pom, 'utf8')
  const deps = []
  const dependencyBlocks = xml.match(/<dependency>[\s\S]*?<\/dependency>/g) || []
  for (const block of dependencyBlocks) {
    const group = block.match(/<groupId>([^<]+)<\/groupId>/)?.[1]
    const artifact = block.match(/<artifactId>([^<]+)<\/artifactId>/)?.[1]
    if (group === 'com.mallagent' && artifact && artifact !== module.artifact) deps.push(artifact)
  }
  graph.set(module.artifact, [...new Set(deps)].sort())
}

const errors = []
const allowedBusinessDeps = new Set([
  'mall-common-core',
  'mall-common-web',
  'mall-api-user',
  'mall-api-product',
  'mall-api-inventory',
  'mall-api-trade',
  'mall-api-payment'
])

for (const module of modules) {
  const deps = graph.get(module.artifact)
  if (module.type === 'common' && module.artifact === 'mall-common-core' && deps.length > 0) {
    errors.push(`mall-common-core must not depend on internal modules: ${deps.join(', ')}`)
  }
  if (module.artifact === 'mall-common-web' && JSON.stringify(deps) !== JSON.stringify(['mall-common-core'])) {
    errors.push(`mall-common-web must depend only on mall-common-core: ${deps.join(', ')}`)
  }
  if (module.type === 'api' && deps.length > 0) {
    errors.push(`${module.artifact} must not depend on internal modules: ${deps.join(', ')}`)
  }
  if (module.type === 'business') {
    const invalid = deps.filter((dep) => !allowedBusinessDeps.has(dep))
    if (invalid.length > 0) errors.push(`${module.artifact} has invalid dependencies: ${invalid.join(', ')}`)
  }
  if (module.type === 'gateway') {
    const invalid = deps.filter((dep) => dep !== 'mall-common-core')
    if (invalid.length > 0) {
      errors.push(`mall-gateway may only depend on mall-common-core internally, found: ${invalid.join(', ')}`)
    }
  }
  if (module.type === 'app') {
    const businessModules = modules.filter((m) => m.type === 'business').map((m) => m.artifact)
    const missing = businessModules.filter((m) => !deps.includes(m))
    if (missing.length > 0) errors.push(`mall-app is missing business modules: ${missing.join(', ')}`)
    if (deps.includes('mall-gateway')) errors.push('mall-app must not depend on mall-gateway')
  }
}

function visit(node, path, visiting, visited) {
  if (visiting.has(node)) {
    errors.push(`dependency cycle: ${[...path, node].join(' -> ')}`)
    return
  }
  if (visited.has(node)) return
  visiting.add(node)
  for (const dep of graph.get(node) || []) visit(dep, [...path, node], visiting, visited)
  visiting.delete(node)
  visited.add(node)
}
for (const module of modules) visit(module.artifact, [], new Set(), new Set())

console.log('module dependency graph:')
for (const module of modules) {
  console.log(`  ${module.artifact} -> ${graph.get(module.artifact).length ? graph.get(module.artifact).join(', ') : '(none)'}`)
}
if (errors.length > 0) {
  console.error('\nmodule dependency errors:')
  for (const error of errors) console.error(`  - ${error}`)
  process.exit(1)
}
console.log('\nMODULE DEPENDENCY CHECK PASS')
