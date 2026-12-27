// Supplemental host render. The Android adapter is tested separately.
const fs = require("node:fs");
const crypto = require("node:crypto");
const {PNG} = require("pngjs");
const started = performance.now();
const native = require("@maplibre/maplibre-gl-native");
const root = __dirname + "/src/main/assets/pilot-v1/";
const inventory = new Map(fs.readFileSync(root + "inventory.sha256", "utf8").trim().split("\n")
    .map(line => line.split("  ").reverse()));
const files = new Map();
for (const [name, pin] of inventory) {
    const data = fs.readFileSync(root + name);
    if (crypto.createHash("sha256").update(data).digest("hex") !== pin) throw Error(name);
    files.set("asset://pilot-v1/" + name, data);
}
const requests = new Set();
const ratio = Number(process.argv[2] ?? 1);
if (![1, 2].includes(ratio)) throw Error("Expected scale 1 or 2");
const map = new native.Map({
    ratio,
    request({url}, callback) {
        if (!files.has(url)) throw Error("Unexpected resource: " + url);
        requests.add(url);
        callback(null, {data: files.get(url)});
    },
});
const views = [
    ["center", [77.23388671875, 28.61345942400442], 14],
    ["west", [77.2299, 28.6173], 15],
    ["east", [77.2379, 28.6096], 15],
];
fs.mkdirSync("build/evidence", {recursive: true});
map.load(JSON.parse(files.get("asset://pilot-v1/style.json")));
function render() {
    const [name, center, zoom] = views.shift();
    const width = 480, height = 440;
    map.render({center, zoom, width, height}, (error, data) => {
        if (error) throw error;
        if (data.length !== width * height * ratio ** 2 * 4) throw Error("Unexpected size");
        let ink = 0, blue = 0;
        for (let i = 0; i < data.length; i += 4) {
            if (data[i+3] !== 255) throw Error("Incomplete frame");
            if (data[i] < 45 && data[i+1] < 65 && data[i+2] < 95) ink++;
            if (data[i] < 50 && data[i+2] > 130) blue++;
        }
        if (ink < 10 || blue < 10) throw Error("Missing label or marker pixels");
        const ms = Math.round(performance.now() - started);
        fs.writeFileSync("build/evidence/" + name + "@" + ratio + "x.png", PNG.sync.write({width: width * ratio, height: height * ratio, data}));
        console.log(name, ms, "ms elapsed", process.resourceUsage().maxRSS, "KiB peak RSS");
        if (views.length) return render();
        map.release();
        for (const url of files.keys()) {
            if (url.endsWith(".pbf") || url.includes(ratio === 2 ? "marker@2x." : "marker.")) {
                if (!requests.has(url)) throw Error("Unused resource: " + url);
            }
        }
        console.log([...requests].sort().join("\n"));
    });
}
render();
