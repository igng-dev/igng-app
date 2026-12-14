import { Node, mergeAttributes } from '@tiptap/core';

const LEGACY_VIDEO_LINE_RE = /^@\[([^\]]*)\]\((https?:\/\/[^\s)]+)\)$/;

/**
 * Converts legacy Android `@[label](url)` lines into desktop-compatible `<div data-video-embed>`
 * HTML blocks while skipping fenced code blocks.
 */
export function preprocessLegacyVideos(source) {
  if (!source || typeof source !== 'string') return source || '';
  const lines = source.replace(/\r\n/g, '\n').split('\n');
  const out = [];
  let inFence = false;
  let fenceMarker = '';

  for (const line of lines) {
    const trimmed = line.trim();
    if (!inFence && (trimmed.startsWith('```') || trimmed.startsWith('~~~'))) {
      inFence = true;
      fenceMarker = trimmed.slice(0, 3);
      out.push(line);
      continue;
    }
    if (inFence) {
      if (trimmed.startsWith(fenceMarker)) {
        inFence = false;
        fenceMarker = '';
      }
      out.push(line);
      continue;
    }

    const m = LEGACY_VIDEO_LINE_RE.exec(trimmed);
    if (m) {
      const title = (m[1] || '视频').trim();
      const src = m[2].trim();
      out.push(serializeVideoEmbedHtml(src, title));
    } else {
      out.push(line);
    }
  }
  return out.join('\n');
}

export function serializeVideoEmbedHtml(src, title = '') {
  const safeSrc = escapeAttr(src || '');
  const titleAttr = title ? ` data-title="${escapeAttr(title)}"` : '';
  return `<div data-video-embed=""${titleAttr} style="position:relative;padding-bottom:56.25%;height:0;overflow:hidden;max-width:100%;background:#000;border-radius:8px;margin:1rem 0;"><iframe src="${safeSrc}" width="100%" height="400" frameborder="0" allowfullscreen="true" style="position:absolute;top:0;left:0;width:100%;height:100%;"></iframe></div>`;
}

/**
 * VideoEmbed node matching `IGNG站点/apps/bbs-dash/components/VideoEmbed.js` 1:1 in HTML/Markdown
 * output, rendered as a clean offline Quiet Craft preview card inside the mobile editor so external
 * iframes never make unauthorized network requests or steal touch focus.
 */
export const VideoEmbed = Node.create({
  name: 'videoEmbed',
  group: 'block',
  atom: true,
  selectable: true,
  draggable: false,

  addAttributes() {
    return {
      src: { default: '' },
      title: { default: '' },
      width: { default: '100%' },
      height: { default: '400' },
    };
  },

  parseHTML() {
    return [
      {
        tag: 'div[data-video-embed]',
        getAttrs: (dom) => ({
          src: dom.querySelector('iframe')?.getAttribute('src') || '',
          title: dom.getAttribute('data-title') || '',
          width: dom.querySelector('iframe')?.getAttribute('width') || '100%',
          height: dom.querySelector('iframe')?.getAttribute('height') || '400',
        }),
      },
    ];
  },

  renderHTML({ HTMLAttributes }) {
    const { title, ...iframeAttrs } = HTMLAttributes;
    const wrapperAttrs = {
      'data-video-embed': '',
      style:
        'position:relative;padding-bottom:56.25%;height:0;overflow:hidden;max-width:100%;background:#000;border-radius:8px;margin:1rem 0;',
    };
    if (title) {
      wrapperAttrs['data-title'] = title;
    }
    return [
      'div',
      wrapperAttrs,
      [
        'iframe',
        mergeAttributes(iframeAttrs, {
          src: iframeAttrs.src,
          width: iframeAttrs.width || '100%',
          height: iframeAttrs.height || '400',
          frameborder: '0',
          allowfullscreen: 'true',
          style: 'position:absolute;top:0;left:0;width:100%;height:100%;',
        }),
      ],
    ];
  },

  addStorage() {
    return {
      markdown: {
        serialize(state, node) {
          const src = (node.attrs.src || '').trim();
          if (!src) return;
          state.write(serializeVideoEmbedHtml(src, node.attrs.title || ''));
          state.closeBlock(node);
        },
        parse: {},
      },
    };
  },

  addCommands() {
    return {
      setVideoEmbed:
        (attrs) =>
        ({ commands }) =>
          commands.insertContent({
            type: this.name,
            attrs,
          }),
    };
  },

  addNodeView() {
    return ({ node, editor, getPos }) => {
      const card = document.createElement('div');
      card.className = 'bbs-video-card';
      card.contentEditable = 'false';

      const icon = document.createElement('div');
      icon.className = 'bbs-video-icon';
      icon.textContent = '▶';

      const body = document.createElement('div');
      body.className = 'bbs-video-body';

      const titleEl = document.createElement('div');
      titleEl.className = 'bbs-video-title';

      const urlEl = document.createElement('div');
      urlEl.className = 'bbs-video-url';

      const hintEl = document.createElement('div');
      hintEl.className = 'bbs-video-hint';
      hintEl.textContent = '编辑';

      body.appendChild(titleEl);
      body.appendChild(urlEl);
      card.appendChild(icon);
      card.appendChild(body);
      card.appendChild(hintEl);

      let currentNode = node;

      const syncDom = (n) => {
        currentNode = n;
        const src = (n.attrs.src || '').trim();
        const customTitle = (n.attrs.title || '').trim();
        let host = '嵌入视频';
        try {
          if (src) host = new URL(src).hostname;
        } catch (_) {
          // keep default label
        }
        titleEl.textContent = customTitle || `嵌入视频 · ${host}`;
        urlEl.textContent = src || '轻点设置视频地址';
      };

      card.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        if (!editor.isEditable) return;
        const pos = typeof getPos === 'function' ? getPos() : -1;
        if (pos >= 0) {
          try {
            editor.commands.setNodeSelection(pos);
          } catch (_) {
            // ignore
          }
        }
        if (window.IgngEditorHost?.onVideoTap) {
          window.IgngEditorHost.onVideoTap(
            JSON.stringify({
              pos,
              src: currentNode.attrs.src || '',
              title: currentNode.attrs.title || '',
            })
          );
        }
      });

      syncDom(node);

      return {
        dom: card,
        update(updatedNode) {
          if (updatedNode.type !== node.type) return false;
          syncDom(updatedNode);
          return true;
        },
        selectNode() {
          card.classList.add('ProseMirror-selectednode');
        },
        deselectNode() {
          card.classList.remove('ProseMirror-selectednode');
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
