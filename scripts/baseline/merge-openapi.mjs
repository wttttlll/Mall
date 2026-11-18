import fs from 'node:fs'

const [firstPath, secondPath, outputPath] = process.argv.slice(2)
if (!firstPath || !secondPath || !outputPath) {
  console.error('usage: node merge-openapi.mjs <a.json> <b.json> <out.json>')
  process.exit(2)
}

const first = JSON.parse(fs.readFileSync(firstPath, 'utf8'))
const second = JSON.parse(fs.readFileSync(secondPath, 'utf8'))
const merged = {
  openapi: first.openapi || second.openapi,
  info: first.info || second.info,
  paths: {},
  components: { schemas: {} }
}

const duplicates = []
const schemaConflicts = []
for (const doc of [first, second]) {
  for (const [path, item] of Object.entries(doc.paths || {})) {
    if (path.startsWith('/internal/')) continue
    if (merged.paths[path]) duplicates.push(path)
    merged.paths[path] = item
  }
  for (const [name, schema] of Object.entries(doc.components?.schemas || {})) {
    if (merged.components.schemas[name]
        && JSON.stringify(merged.components.schemas[name]) !== JSON.stringify(schema)) {
      schemaConflicts.push(name)
    }
    merged.components.schemas[name] = schema
  }
}

const referenced = new Set()
function collect(value) {
  if (Array.isArray(value)) return value.forEach(collect)
  if (!value || typeof value !== 'object') return
  for (const [key, item] of Object.entries(value)) {
    if (key === '$ref' && typeof item === 'string' && item.startsWith('#/components/schemas/')) {
      referenced.add(item.substring('#/components/schemas/'.length))
    } else {
      collect(item)
    }
  }
}
collect(merged.paths)
let changed = true
while (changed) {
  changed = false
  for (const name of [...referenced]) {
    const schema = merged.components.schemas[name]
    if (!schema) continue
    const before = referenced.size
    collect(schema)
    if (referenced.size !== before) changed = true
  }
}
for (const name of Object.keys(merged.components.schemas)) {
  if (!referenced.has(name)) delete merged.components.schemas[name]
}

fs.writeFileSync(outputPath, JSON.stringify(merged, null, 2))
console.log(`merged public paths: ${Object.keys(merged.paths).length}`)
console.log(`duplicate paths: ${duplicates.length}`)
if (duplicates.length) console.log(duplicates.join('\n'))
console.log(`schema conflicts: ${schemaConflicts.length}`)
if (schemaConflicts.length) console.log(schemaConflicts.join('\n'))
process.exit(duplicates.length === 0 && schemaConflicts.length === 0 ? 0 : 1)
