'use strict';

// Decode one local media file at a time. Only the new JPEG leaves the browser.
function thumbnailKind(file) {
  const type = file.type.toLowerCase();
  if (type.startsWith('video/')) return 'video';
  if (type.startsWith('image/') && type !== 'image/svg+xml') return 'img';
  if (type && type !== 'application/octet-stream') return null;
  if (/\.(mp4|mov|m4v|webm|mkv)$/i.test(file.name)) return 'video';
  if (/\.(jpe?g|png|webp|gif|avif|heic|heif|bmp)$/i.test(file.name)) return 'img';
  return null;
}

function mediaEvent(media, event, signal) {
  return new Promise((resolve, reject) => {
    function finish(error) {
      clearTimeout(timer);
      media.removeEventListener(event, success);
      media.removeEventListener('error', failure);
      signal.removeEventListener('abort', failure);
      if (error) reject(error);
      else resolve();
    }
    const success = () => finish();
    const failure = () => finish(new Error('Preview unavailable'));
    const timer = setTimeout(failure, 5000);
    media.addEventListener(event, success);
    media.addEventListener('error', failure);
    signal.addEventListener('abort', failure);
    if (signal.aborted) failure();
  });
}

async function mediaThumbnail(file, kind, signal) {
  const media = document.createElement(kind);
  const video = kind === 'video';
  // Some pickers omit the MIME type. Keep a Blob view over the original
  // bytes and supply the container hint needed by native video decoders.
  const videoTypes = {mp4:'video/mp4',m4v:'video/mp4',mov:'video/quicktime',webm:'video/webm',mkv:'video/x-matroska'};
  const hint = video && videoTypes[file.name.split('.').pop().toLowerCase()];
  const url = URL.createObjectURL(hint && !file.type.startsWith('video/') ? file.slice(0,file.size,hint) : file);
  try {
    if (video) {
      media.preload = 'auto';
      media.muted = true;
      media.playsInline = true;
    }
    const loaded = mediaEvent(media, video ? 'loadeddata' : 'load', signal);
    media.src = url;
    await loaded;
    if (video && Number.isFinite(media.duration) && media.duration > 0.1) {
      const seeked = mediaEvent(media, 'seeked', signal);
      media.currentTime = Math.min(1, media.duration / 4);
      await seeked;
    }
    const width = video ? media.videoWidth : media.naturalWidth;
    const height = video ? media.videoHeight : media.naturalHeight;
    if (!width || !height || signal.aborted) return null;
    const canvas = document.createElement('canvas');
    for (const edge of [192,128]) {
      const scale = Math.min(1, edge / Math.max(width,height));
      canvas.width = Math.max(1,Math.round(width * scale));
      canvas.height = Math.max(1,Math.round(height * scale));
      const context = canvas.getContext('2d', {alpha:false});
      context.fillStyle = '#2b302e';
      context.fillRect(0,0,canvas.width,canvas.height);
      context.drawImage(media,0,0,canvas.width,canvas.height);
      const jpeg = await new Promise(resolve => canvas.toBlob(resolve,'image/jpeg',0.74));
      if (jpeg?.type === 'image/jpeg' && jpeg.size > 0 && jpeg.size <= 32768) return jpeg;
    }
    return null;
  } finally {
    media.removeAttribute('src');
    if (video) media.load();
    URL.revokeObjectURL(url);
  }
}
