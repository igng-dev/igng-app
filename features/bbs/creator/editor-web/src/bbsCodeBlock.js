import { CodeBlockLowlight } from '@tiptap/extension-code-block-lowlight';

/**
 * Extends CodeBlockLowlight with a lightweight Quiet Craft header bar so mobile users can tap the
 * language pill to open the native Compose language picker (with custom language input).
 */
export const BbsCodeBlock = CodeBlockLowlight.extend({
  addNodeView() {
    return ({ node, editor, getPos }) => {
      const wrapper = document.createElement('div');
      wrapper.className = 'bbs-code-block';

      const header = document.createElement('div');
      header.className = 'bbs-code-header';
      header.contentEditable = 'false';

      const langBtn = document.createElement('button');
      langBtn.type = 'button';
      langBtn.className = 'bbs-code-lang-btn';

      const pre = document.createElement('pre');
      pre.className = 'bbs-code-pre';

      const code = document.createElement('code');
      pre.appendChild(code);

      header.appendChild(langBtn);
      wrapper.appendChild(header);
      wrapper.appendChild(pre);

      let currentNode = node;

      const syncLang = (n) => {
        currentNode = n;
        const lang = (n.attrs.language || '').trim();
        langBtn.textContent = `${lang || 'plaintext'} ▾`;
        code.className = lang ? `language-${lang}` : '';
      };

      langBtn.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        if (!editor.isEditable) return;
        const pos = typeof getPos === 'function' ? getPos() : -1;
        if (window.IgngEditorHost?.onCodeLangTap) {
          window.IgngEditorHost.onCodeLangTap(
            JSON.stringify({
              pos,
              language: currentNode.attrs.language || '',
            })
          );
        }
      });

      syncLang(node);

      return {
        dom: wrapper,
        contentDOM: code,
        update(updatedNode) {
          if (updatedNode.type !== node.type) return false;
          syncLang(updatedNode);
          return true;
        },
      };
    };
  },
});
