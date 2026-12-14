import { Image } from '@tiptap/extension-image';

export const LOCAL_ORIGIN = 'https://bbs-editor.local';

export function buildDisplayImageUrl(canonicalSrc, uploadId) {
  if (uploadId) {
    return `${LOCAL_ORIGIN}/local-preview/${encodeURIComponent(uploadId)}`;
  }
  if (!canonicalSrc) return '';
  return `${LOCAL_ORIGIN}/media?src=${encodeURIComponent(canonicalSrc)}`;
}

/**
 * Custom Image extension preserving canonical backend URLs (`src`) for lossless Markdown/HTML
 * serialization while proxying all visual rendering through Kotlin's authenticated `mediaOkHttpClient`
 * or local upload preview stream.
 */
export const BbsImage = Image.extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      'data-align': {
        default: 'center',
        parseHTML: (el) => el.getAttribute('data-align') || 'center',
        renderHTML: (attrs) => {
          const align = attrs['data-align'];
          if (!align || align === 'center') return {};
          return { 'data-align': align };
        },
      },
      width: {
        default: null,
        parseHTML: (el) => el.getAttribute('width'),
        renderHTML: (attrs) => (attrs.width ? { width: attrs.width } : {}),
      },
      height: {
        default: null,
        parseHTML: (el) => el.getAttribute('height'),
        renderHTML: (attrs) => (attrs.height ? { height: attrs.height } : {}),
      },
      uploadId: {
        default: null,
        parseHTML: () => null,
        renderHTML: () => ({}),
      },
      uploadFailed: {
        default: false,
        parseHTML: () => false,
        renderHTML: () => ({}),
      },
    };
  },

  addStorage() {
    const parentStorage = this.parent?.() || {};
    return {
      ...parentStorage,
      markdown: {
        serialize(state, node) {
          if (node.attrs.uploadId && !node.attrs.src) {
            // Transient uploading placeholder should never pollute saved Markdown.
            return;
          }
          const src = node.attrs.src || '';
          if (!src) return;
          const alt = (node.attrs.alt || '').replace(/\]/g, '\\]');
          const align = node.attrs['data-align'];
          const width = node.attrs.width;
          const height = node.attrs.height;
          if ((align && align !== 'center') || width || height) {
            const attrs = [`src="${escapeAttr(src)}"`];
            if (alt) attrs.push(`alt="${escapeAttr(alt)}"`);
            if (align && align !== 'center') attrs.push(`data-align="${escapeAttr(align)}"`);
            if (width) attrs.push(`width="${escapeAttr(String(width))}"`);
            if (height) attrs.push(`height="${escapeAttr(String(height))}"`);
            state.write(`<img ${attrs.join(' ')}>`);
          } else {
            const title = node.attrs.title ? ` "${node.attrs.title.replace(/"/g, '\\"')}"` : '';
            state.write(`![${alt}](${src}${title})`);
          }
          if (!node.isInline) {
            state.closeBlock(node);
          }
        },
        parse: parentStorage.markdown?.parse || {},
      },
    };
  },

  addNodeView() {
    return ({ node, editor, getPos }) => {
      const figure = document.createElement('figure');
      figure.className = 'bbs-image-node';
      figure.contentEditable = 'false';

      const frame = document.createElement('div');
      frame.className = 'bbs-image-frame';

      const img = document.createElement('img');
      img.className = 'bbs-image-el';
      img.decoding = 'async';

      const badge = document.createElement('div');
      badge.className = 'bbs-image-badge';
      badge.hidden = true;

      const caption = document.createElement('figcaption');
      caption.className = 'bbs-image-caption';
      caption.hidden = true;

      frame.appendChild(img);
      frame.appendChild(badge);
      figure.appendChild(frame);
      figure.appendChild(caption);

      let currentNode = node;
      let loadFailed = false;

      const syncDom = (n) => {
        currentNode = n;
        const align = n.attrs['data-align'] || 'center';
        figure.setAttribute('data-align', align);
        figure.classList.toggle('is-uploading', Boolean(n.attrs.uploadId));
        figure.classList.toggle('is-failed', Boolean(n.attrs.uploadFailed));

        const nextUrl = buildDisplayImageUrl(n.attrs.src, n.attrs.uploadId);
        if (nextUrl && img.getAttribute('data-display-src') !== nextUrl) {
          loadFailed = false;
          img.setAttribute('data-display-src', nextUrl);
          img.src = nextUrl;
        }
        img.alt = n.attrs.alt || '';

        if (n.attrs.uploadFailed) {
          badge.textContent = '上传失败 · 轻点处理';
          badge.className = 'bbs-image-badge is-error';
          badge.hidden = false;
        } else if (n.attrs.uploadId) {
          badge.textContent = '正在上传…';
          badge.className = 'bbs-image-badge';
          badge.hidden = false;
        } else if (loadFailed) {
          badge.textContent = '图片加载失败 · 轻点重试';
          badge.className = 'bbs-image-badge is-error';
          badge.hidden = false;
        } else {
          badge.hidden = true;
        }

        const altText = (n.attrs.alt || '').trim();
        if (altText) {
          caption.textContent = altText;
          caption.hidden = false;
        } else {
          caption.hidden = true;
        }
      };

      img.addEventListener('load', () => {
        loadFailed = false;
        if (!currentNode.attrs.uploadId && !currentNode.attrs.uploadFailed) {
          badge.hidden = true;
        }
      });

      img.addEventListener('error', () => {
        loadFailed = true;
        if (!currentNode.attrs.uploadId && !currentNode.attrs.uploadFailed) {
          badge.textContent = '图片加载失败 · 轻点重试';
          badge.className = 'bbs-image-badge is-error';
          badge.hidden = false;
        }
      });

      figure.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        if (!editor.isEditable) return;
        const pos = typeof getPos === 'function' ? getPos() : -1;
        if (pos >= 0) {
          try {
            editor.commands.setNodeSelection(pos);
          } catch (_) {
            // ignore selection edge
          }
        }
        if (loadFailed && !currentNode.attrs.uploadId) {
          loadFailed = false;
          badge.hidden = true;
          const retryUrl = buildDisplayImageUrl(currentNode.attrs.src, null);
          img.src = `${retryUrl}&_r=${Date.now()}`;
          return;
        }
        if (window.IgngEditorHost?.onImageTap) {
          window.IgngEditorHost.onImageTap(
            JSON.stringify({
              pos,
              src: currentNode.attrs.src || '',
              alt: currentNode.attrs.alt || '',
              align: currentNode.attrs['data-align'] || 'center',
              uploadId: currentNode.attrs.uploadId || '',
              uploadFailed: Boolean(currentNode.attrs.uploadFailed),
            })
          );
        }
      });

      syncDom(node);

      return {
        dom: figure,
        update(updatedNode) {
          if (updatedNode.type !== node.type) return false;
          syncDom(updatedNode);
          return true;
        },
        selectNode() {
          figure.classList.add('ProseMirror-selectednode');
        },
        deselectNode() {
          figure.classList.remove('ProseMirror-selectednode');
        },
      };
    };
  },
});

function escapeAttr(val) {
  return String(val)
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}
