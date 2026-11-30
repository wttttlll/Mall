import fs from 'node:fs'
import path from 'node:path'
import { generateKeyPairSync } from 'node:crypto'

const outDir = process.argv[2] || path.join(process.cwd(), '.run', 'jwt')
fs.mkdirSync(outDir, { recursive: true })

const privatePath = path.join(outDir, 'private.pem')
const publicPath = path.join(outDir, 'public.pem')

if (fs.existsSync(privatePath) && fs.existsSync(publicPath)) {
  console.log(`JWT keys already exist: ${outDir}`)
  process.exit(0)
}

const { privateKey, publicKey } = generateKeyPairSync('rsa', {
  modulusLength: 2048,
  publicKeyEncoding: { type: 'spki', format: 'pem' },
  privateKeyEncoding: { type: 'pkcs8', format: 'pem' }
})

fs.writeFileSync(privatePath, privateKey, { encoding: 'utf8', mode: 0o600 })
fs.writeFileSync(publicPath, publicKey, { encoding: 'utf8', mode: 0o644 })
console.log(`JWT keys generated: ${outDir}`)
