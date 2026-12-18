import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const webDir = path.resolve(__dirname, '..');
const repoRoot = path.resolve(webDir, '..');

const modelSrc = path.join(repoRoot, 'app/src/main/assets/pose_landmarker_lite.task');
const wasmSrcDir = path.join(webDir, 'node_modules/@mediapipe/tasks-vision/wasm');
const outDir = path.join(webDir, 'public/mediapipe');
const wasmOutDir = path.join(outDir, 'wasm');

fs.mkdirSync(wasmOutDir, { recursive: true });

if (fs.existsSync(modelSrc)) {
  fs.copyFileSync(modelSrc, path.join(outDir, 'pose_landmarker_lite.task'));
} else {
  throw new Error(`Missing bundled MediaPipe model at ${modelSrc}`);
}

if (fs.existsSync(wasmSrcDir)) {
  for (const name of fs.readdirSync(wasmSrcDir)) {
    fs.copyFileSync(path.join(wasmSrcDir, name), path.join(wasmOutDir, name));
  }
} else {
  throw new Error(`Missing @mediapipe/tasks-vision wasm directory at ${wasmSrcDir}`);
}

console.log('Prepared offline MediaPipe model and WASM assets in web/public/mediapipe/');
