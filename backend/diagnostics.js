'use strict';
const { execFile } = require('node:child_process');
function probe(command, args, execute = execFile) {
  return new Promise(resolve => {
    execute(command, args, { timeout: 5000, maxBuffer: 16384, windowsHide: true }, (error, stdout) => {
      const first = String(stdout || '').split(/\r?\n/)[0];
      const version = first.match(/\b\d+(?:\.\d+){1,3}\b/)?.[0] || null;
      resolve({ available: !error, version: error ? null : version });
    });
  });
}
async function diagnostics(python, execute = execFile) {
  const [ytDlp, ffmpeg] = await Promise.all([probe(python, ['-m', 'yt_dlp', '--version'], execute), probe('ffmpeg', ['-version'], execute)]);
  return { schema: 1, node: process.versions.node, ytDlp, ffmpeg };
}
module.exports = { probe, diagnostics };
