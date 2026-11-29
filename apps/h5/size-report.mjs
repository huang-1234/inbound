// import esbuild from '../../node_modules/.pnpm/esbuild@0.25.12/node_modules/esbuild/lib/main.js'
// import { gzipSync } from 'node:zlib'

// const cases = {
//   'base-ui/button': "export { Button } from '@base-ui/react/button'",
//   'base-ui/input': "export { Input } from '@base-ui/react/input'",
//   'base-ui/select': "export { Select } from '@base-ui/react/select'",
//   'base-ui/select-value-only': "export { Select } from '@base-ui/react/select'",
// }
// for (const [name, code] of Object.entries(cases)) {
//   const out = await esbuild.build({
//     stdin: { contents: code, resolveDir: process.cwd(), loader: 'tsx' },
//     bundle: true, minify: true, write: false, format: 'esm',
//     external: ['react', 'react-dom', 'react/jsx-runtime'],
//     metafile: true,
//   })
//   const buf = Buffer.from(out.outputFiles[0].contents)
//   const outs = Object.values(out.metafile.outputs)[0]
//   const inputs = Object.entries(outs.inputs).sort((a,b)=>b[1].bytesInOutput-a[1].bytesInOutput)
//   console.log('===', name, 'min', (buf.length/1024).toFixed(1)+'KB', 'gzip', (gzipSync(buf).length/1024).toFixed(1)+'KB')
//   for (const [f, v] of inputs.slice(0, 8)) {
//     console.log('   ', (v.bytesInOutput/1024).toFixed(1)+'KB', f.replace(/^node_modules\//,''))
//   }
// }
