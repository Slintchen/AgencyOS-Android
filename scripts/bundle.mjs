// Run with Node 22.18+ (native TypeScript loading) and the Web workspace's installed dependencies.
import { existsSync, lstatSync, readdirSync, readFileSync } from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const android = fileURLToPath(new URL("../", import.meta.url));
const mobile = path.join(android, "mobile");
const runtime = path.join(android, ".runtime");
const outDir = path.resolve(android, process.env.AGENCYOS_BUNDLE_OUT || ".runtime/assets/web");

// Vite empties outDir, so neither the runtime root itself nor redirected paths are safe.
const relative = path.relative(runtime, outDir);
if (!relative || path.isAbsolute(relative) || relative.split(path.sep)[0] === "..") {
  throw new Error("AGENCYOS_BUNDLE_OUT must be a subdirectory of the Android repo's .runtime");
}
let parent = android;
for (const segment of [".runtime", ...relative.split(path.sep)]) {
  parent = path.join(parent, segment);
  if (lstatSync(parent, { throwIfNoEntry: false })?.isSymbolicLink()) {
    throw new Error(`Refusing to empty a linked output path: ${parent}`);
  }
}

if (!process.env.AGENCYOS_ROOT) throw new Error("Set AGENCYOS_ROOT to the AgencyOS checkout");
const web = path.resolve(process.env.AGENCYOS_ROOT, "apps/web");
const requireWeb = createRequire(path.join(web, "package.json"));
const { build, mergeConfig, normalizePath } = await import(
  pathToFileURL(requireWeb.resolve("vite"))
);
// Loading the config natively avoids Vite's temporary config bundle in the read-only checkout.
const { default: configure } = await import(pathToFileURL(path.join(web, "vite.config.ts")));
const upstream = await configure({ command: "build", mode: "production" });
const directories = readdirSync(mobile, { withFileTypes: true })
  .filter((entry) => entry.isDirectory())
  .map((entry) => entry.name)
  .sort();
const imports = [];
const patches = [];
for (const dir of directories) {
  if (existsSync(path.join(mobile, dir, "index.ts"))) {
    imports.push(`import ${JSON.stringify(`@android/${dir}/index.ts`)};`);
  }
  const patch = path.join(mobile, dir, "patch.mjs");
  if (existsSync(patch)) {
    const { transform } = await import(pathToFileURL(patch));
    if (typeof transform !== "function") throw new TypeError(`${patch} must export transform`);
    patches.push({ patch, transform });
  }
}

const publicAssets = [
  /^(?:agencyos-\d+\.png|favicon\.svg|manifest\.webmanifest|module\.json)$/,
  /^downloads\/[^/]+\.zip$/,
  /^licenses\/[^/]+\.txt$/,
  /^fonts\/.+\.(?:ttf|woff2?|txt|md)$/,
  /^module-cards\/.+\.(?:webp|svg|png)$/,
];

const androidPlugin = {
  name: "agencyos-android",
  enforce: "pre",
  transform(source, id) {
    if (id.includes("\0") || id.includes("?")) return;
    const file = normalizePath(path.relative(web, id));
    if (!file.startsWith("src/")) return;
    let code = source;
    for (const { patch, transform } of patches) {
      code = transform(file, code);
      if (typeof code !== "string") throw new TypeError(`${patch}: expected a string for ${file}`);
    }
    if (file === "src/main.tsx") code += `\n${imports.join("\n")}\n`;
    if (code !== source) return { code, map: null };
  },
  transformIndexHtml(html) {
    return html.replace(/<html\b[^>]*>/i, (tag) => {
      const attr = /(\sclass\s*=\s*)(["'])(.*?)\2/i;
      if (!attr.test(tag)) return tag.replace(/>$/, ' class="agency-android">');
      return tag.replace(
        attr,
        (_, key, quote, value) => `${key}${quote}${value} agency-android${quote}`,
      );
    });
  },
  generateBundle() {
    // Keep the public URL layout, but never recursively copy a checkout or hidden/local files.
    const publicDir = path.join(web, "public");
    for (const entry of readdirSync(publicDir, { recursive: true, withFileTypes: true })) {
      if (!entry.isFile()) continue;
      const file = path.join(entry.parentPath, entry.name);
      const fileName = normalizePath(path.relative(publicDir, file));
      if (fileName.split("/").some((part) => part.startsWith("."))) continue;
      if (!publicAssets.some((pattern) => pattern.test(fileName))) continue;
      this.emitFile({ type: "asset", fileName, source: readFileSync(file) });
    }
  },
};

// Pass the pre-plugin first: plugin-react also uses enforce: 'pre'.
const config = mergeConfig({ plugins: [androidPlugin] }, upstream);
await build(
  mergeConfig(config, {
    root: web,
    configFile: false,
    envFile: false,
    cacheDir: path.join(runtime, "vite"),
    resolve: {
      alias: { "@android": normalizePath(mobile), "@web": normalizePath(path.join(web, "src")) },
      dedupe: [...Object.keys(requireWeb("./package.json").dependencies), "react-router"],
    },
    build: { outDir, emptyOutDir: true, copyPublicDir: false, sourcemap: false },
  }),
);
