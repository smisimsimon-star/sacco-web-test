// Safari 27.2 bug (WebKit 329421, CMP-10986): tail calls into Wasm turn 0 and 1 into NaN, so Compose draws a white page.
// This stops Skiko's wrappers being tail calls. Remove once iOS 27.2 is gone.
const fs = require("fs"), path = require("path");
const loader = path.join(__dirname, "skiko-no-tail-call.cjs");
fs.writeFileSync(loader, `module.exports = function (src) {
  let n = 0;
  const out = src.replace(/=\\s*\\(\\.\\.\\.a\\)\\s*=>\\s*\\((\\w+)\\s*=\\s*(loadedWasm\\._\\["[^"]+"\\])\\)\\(\\.\\.\\.a\\)/g,
    (m, name, target) => { n++; return "= (...a) => { try { return (" + name + " = " + target + ")(...a) } catch (e) { throw e } }"; });
  if (!n) throw new Error("Skiko wrappers not found");
  return out;
};`);
config.module.rules.push({ test: /skiko\.mjs$/, use: [loader] });
