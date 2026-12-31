// A private MessagePort is transferred only into the top document after the
// user chooses a destination. No native object is exposed to arbitrary frames.
let waiting = false;
export async function saveToDevice(link: HTMLAnchorElement) {
  if (waiting) return alert('请先完成上一个文件的保存。');
  if (!/^(blob:|data:)/.test(link.href)) return link.click();
  waiting = true;
  const controller = new AbortController();
  let finished = false;
  let port: MessagePort | undefined;
  let timeout: number;
  let receive: ((event: MessageEvent) => void) | undefined;
  function finish(message?: string, interrupted = false) {
    if (finished) return;
    finished = true;
    waiting = false;
    window.clearTimeout(timeout);
    window.removeEventListener('pagehide', leave);
    if (receive) window.removeEventListener('message', receive);
    controller.abort();
    if (port) {
      port.onmessage = port.onmessageerror = null;
      if (interrupted) {
        try { port.postMessage('error'); } catch { /* Native timeout also closes the stream. */ }
      }
      port.close();
    }
    if (message) alert(message);
  }
  function leave() { finish(undefined, true); }
  function arm(ms: number, message: string) {
    window.clearTimeout(timeout);
    timeout = window.setTimeout(() => finish(message, true), ms);
  }
  window.addEventListener('pagehide', leave);
  arm(45000, '读取导出文件超时，请重新导出。');
  try {
    const response = await fetch(link.href, { signal: controller.signal });
    if (!response.ok) throw Error('无法读取文件，请重新导出。');
    const blob = await response.blob();
    if (finished) return;
    if (!blob.size || blob.size > 64 * 1024 * 1024) throw Error('请使用桌面版导出空文件或大于 64 MiB 的文件。');
    const id = Array.from(crypto.getRandomValues(new Uint32Array(3)), n => n.toString(16).padStart(8,'0')).join('');
    receive = (e: MessageEvent) => {
      if (finished || e.source) return;
      if (e.data === 'save-stop:' + id) return finish();
      if (port || e.data !== 'save:' + id || e.ports.length !== 1) return;
      const channel = e.ports[0];
      port = channel;
      const interrupted = '保存中断，文件可能不完整。请重新导出。';
      const fail = () => finish(interrupted, true);
      arm(45000, interrupted);
      let offset = 0;
      let reading = false;
      channel.onmessageerror = fail;
      channel.onmessage = async ({data}) => {
        if (finished) return;
        if (data === 'stop') return finish();
        if (data !== 'next' || reading || offset >= blob.size) return fail();
        reading = true;
        arm(45000, interrupted);
        try {
          const bytes = new Uint8Array(await blob.slice(offset, offset + 32768).arrayBuffer());
          if (finished) return;
          if (!bytes.length) return fail();
          offset += bytes.length;
          reading = false;
          channel.postMessage(btoa(String.fromCharCode(...bytes)));
        } catch { fail(); }
      };
      try { channel.postMessage('ready'); } catch { fail(); }
    };
    arm(315000, '未收到保存结果，请重新导出。');
    window.addEventListener('message', receive);
    const name = link.download || 'AgencyOS';
    if (name.length > 240) throw Error('文件名过长，请缩短名称后重新导出。');
    const params = new URLSearchParams({id, name, size: String(blob.size)});
    location.href = '/__android__/save?' + params;
  } catch (error) {
    finish(error instanceof Error && !(error instanceof TypeError) ? error.message : '无法读取文件，请重新导出。');
  }
}
