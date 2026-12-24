// install.js 의 기기 구분을 Node 로 확인한다. InstallGuideTest(JUnit)가 부른다. 직접: node src/test/js/install.test.mjs
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
(0, eval)(readFileSync(new URL("../../main/resources/static/js/install.js", import.meta.url), "utf8"));
const device = globalThis.ChajagaInstall.device;

const IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
const ANDROID = "Mozilla/5.0 (Linux; Android 15; SM-S921N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36";
const MAC = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15";

assert.equal(device(IPHONE, 5), "ios");
assert.equal(device(ANDROID, 5), "android");
assert.equal(device(MAC, 0), null);
assert.equal(device(MAC, 5), "ios", "아이패드는 맥이라고 알린다");
assert.equal(device("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/140.0.0.0", 10), null);
assert.equal(device(IPHONE + " KAKAOTALK 25.1.0", 5), "inapp");
assert.equal(device(ANDROID + " NAVER(inapp; search; 2000; 12.0.0)", 5), "inapp");
assert.equal(device("Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 ChajagaApp/1.0", 5), null, "찾아가 앱에서는 안내하지 않는다");
