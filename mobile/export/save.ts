// A private MessagePort is transferred only into the top document after the
// user chooses a destination. No native object is exposed to arbitrary frames.
let waiting = false;
export async function saveToDevice(link: HTMLAnchorElement) {
  if (waiting) return alert('请先完成上一个文件的保存。');
  if (!/^(blob:|data:)/.test(link.href)) return link.click();
  waiting = true;
  try {
    const blob = await (await fetch(link.href)).blob();
    if (!blob.size || blob.size > 64 * 1024 * 1024) throw Error('请使用桌面版导出空文件或大于 64 MiB 的文件。');
    const id = Array.from(crypto.getRandomValues(new Uint32Array(3)), n => n.toString(16).padStart(8,'0')).join('');
    const receive = (e: MessageEvent) => {
      if (e.data !== 'save:' + id || e.ports.length !== 1 || e.source) return;
      window.removeEventListener('message', receive);
      clearTimeout(timeout);
      const port = e.ports[0];
      let offset = 0;
      port.onmessage = async ({data}) => {
        if (data !== 'next') { waiting = false; port.close(); return; }
        try {
          const bytes = new Uint8Array(await blob.slice(offset, offset + 32768).arrayBuffer());
          offset += bytes.length;
          port.postMessage(btoa(String.fromCharCode(...bytes)));
        } catch { port.postMessage('error'); }
      };
      port.postMessage('ready');
    };
    const timeout = setTimeout(() => { window.removeEventListener('message', receive); waiting = false; }, 300000);
    window.addEventListener('message', receive);
    const params = new URLSearchParams({id, name: link.download || 'AgencyOS', size: String(blob.size)});
    location.href = '/__android__/save?' + params;
  } catch (error) {
    waiting = false;
    alert(error instanceof Error ? error.message : '无法保存文件');
  }
}
