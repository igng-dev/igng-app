import { Editor } from '@tiptap/core';
import { StarterKit } from '@tiptap/starter-kit';
import { Markdown } from 'tiptap-markdown';
import { Placeholder } from '@tiptap/extension-placeholder';
import { Link } from '@tiptap/extension-link';
import { TaskList } from '@tiptap/extension-task-list';
import { TaskItem } from '@tiptap/extension-task-item';
import { Table } from '@tiptap/extension-table';
import { TableRow } from '@tiptap/extension-table-row';
import { TableCell } from '@tiptap/extension-table-cell';
import { TableHeader } from '@tiptap/extension-table-header';
import { Underline } from '@tiptap/extension-underline';
import { TextAlign } from '@tiptap/extension-text-align';
import { TextStyle } from '@tiptap/extension-text-style';
import { Color } from '@tiptap/extension-color';
import { Highlight } from '@tiptap/extension-highlight';
import { Subscript } from '@tiptap/extension-subscript';
import { Superscript } from '@tiptap/extension-superscript';
import { HorizontalRule } from '@tiptap/extension-horizontal-rule';
import { createLowlight } from 'lowlight';

import bash from 'highlight.js/lib/languages/bash';
import css from 'highlight.js/lib/languages/css';
import diff from 'highlight.js/lib/languages/diff';
import dockerfile from 'highlight.js/lib/languages/dockerfile';
import go from 'highlight.js/lib/languages/go';
import ini from 'highlight.js/lib/languages/ini';
import java from 'highlight.js/lib/languages/java';
import javascript from 'highlight.js/lib/languages/javascript';
import json from 'highlight.js/lib/languages/json';
import kotlin from 'highlight.js/lib/languages/kotlin';
import markdown from 'highlight.js/lib/languages/markdown';
import plaintext from 'highlight.js/lib/languages/plaintext';
import python from 'highlight.js/lib/languages/python';
import rust from 'highlight.js/lib/languages/rust';
import scss from 'highlight.js/lib/languages/scss';
import shell from 'highlight.js/lib/languages/shell';
import sql from 'highlight.js/lib/languages/sql';
import typescript from 'highlight.js/lib/languages/typescript';
import xml from 'highlight.js/lib/languages/xml';
import yaml from 'highlight.js/lib/languages/yaml';

import { BbsImage } from './bbsImage.js';
import { VideoEmbed, preprocessLegacyVideos } from './videoEmbed.js';
import { BbsCodeBlock } from './bbsCodeBlock.js';

const MAX_TITLE_LENGTH = 500;
const lowlight = createLowlight();

lowlight.register({
  bash,
  css,
  diff,
  dockerfile,
  go,
  ini,
  java,
  javascript,
  json,
  kotlin,
  markdown,
  plaintext,
  python,
  rust,
  scss,
  shell,
  sql,
  typescript,
  xml,
  yaml,
});

lowlight.registerAlias({
  js: ['javascript'],
  jsx: ['javascript'],
  ts: ['typescript'],
  tsx: ['typescript'],
  html: ['xml'],
  sh: ['bash'],
  zsh: ['bash'],
  yml: ['yaml'],
  py: ['python'],
  md: ['markdown'],
  kt: ['kotlin'],
  kts: ['kotlin'],
  docker: ['dockerfile'],
  text: ['plaintext'],
  txt: ['plaintext'],
});

const titleEl = document.getElementById('doc-title');
const titleCounterEl = document.getElementById('title-counter');
const metaStripEl = document.getElementById('meta-strip');
const metaStripTextEl = document.getElementById('meta-strip-text');
const editorMountEl = document.getElementById('editor-mount');
const canvasTailEl = document.getElementById('canvas-tail');

let editor = null;
let currentFormat = 'markdown';
let isEditable = true;
let isApplyingExternal = false;
let isTitleComposing = false;
let isEditorComposing = false;
let focusTarget = 'none';
let contentSeq = 0;
let emitTimer = null;
let lastSelectionJson = '';

function host() {
  return window.IgngEditorHost || null;
}

function autoResizeTitle() {
  if (!titleEl) return;
  titleEl.style.height = 'auto';
  titleEl.style.height = `${Math.max(titleEl.scrollHeight, 36)}px`;
  const len = titleEl.value.length;
  if (len >= 420) {
    titleCounterEl.textContent = `${len} / ${MAX_TITLE_LENGTH}`;
    titleCounterEl.classList.toggle('is-over', len >= MAX_TITLE_LENGTH);
    titleCounterEl.hidden = false;
  } else {
    titleCounterEl.hidden = true;
  }
}

function serializeCurrentContent() {
  if (!editor) return '';
  try {
    if (currentFormat === 'markdown' && editor.storage?.markdown?.getMarkdown) {
      return editor.storage.markdown.getMarkdown();
    }
    return editor.getHTML();
  } catch (_) {
    return editor.getHTML();
  }
}

function getPlainLength() {
  if (!editor) return 0;
  try {
    return editor.state.doc.textContent.length;
  } catch (_) {
    return 0;
  }
}

function emitDocumentNow(force = false) {
  if (emitTimer) {
    clearTimeout(emitTimer);
    emitTimer = null;
  }
  if (isApplyingExternal && !force) return;
  const content = serializeCurrentContent();
  const title = titleEl ? titleEl.value : '';
  contentSeq += 1;
  const payload = {
    title,
    content,
    contentLength: content.length,
    plainLength: getPlainLength(),
    seq: contentSeq,
  };
  host()?.onDocumentChanged?.(JSON.stringify(payload));
  return payload;
}

function scheduleDocumentEmit() {
  if (isApplyingExternal) return;
  if (emitTimer) clearTimeout(emitTimer);
  emitTimer = setTimeout(() => {
    emitTimer = null;
    if (!isEditorComposing) {
      emitDocumentNow(false);
    }
  }, 120);
}

function buildSelectionSnapshot() {
  if (!editor) {
    return {
      focusTarget,
      canUndo: false,
      canRedo: false,
      headingLevel: 0,
      isParagraph: true,
      isBold: false,
      isItalic: false,
      isUnderline: false,
      isStrike: false,
      isCode: false,
      isHighlight: false,
      isSubscript: false,
      isSuperscript: false,
      isLink: false,
      linkHref: '',
      selectedText: '',
      isBulletList: false,
      isOrderedList: false,
      isTaskList: false,
      isBlockquote: false,
      isCodeBlock: false,
      codeLanguage: '',
      isTable: false,
      textAlign: 'left',
    };
  }

  let headingLevel = 0;
  for (let lvl = 1; lvl <= 4; lvl += 1) {
    if (editor.isActive('heading', { level: lvl })) {
      headingLevel = lvl;
      break;
    }
  }

  let textAlign = 'left';
  if (editor.isActive({ textAlign: 'center' })) textAlign = 'center';
  else if (editor.isActive({ textAlign: 'right' })) textAlign = 'right';
  else if (editor.isActive({ textAlign: 'justify' })) textAlign = 'justify';

  let selectedText = '';
  try {
    const { from, to } = editor.state.selection;
    if (to > from) {
      selectedText = editor.state.doc.textBetween(from, to, ' ').slice(0, 240);
    }
  } catch (_) {
    selectedText = '';
  }

  const linkHref = editor.getAttributes('link')?.href || '';
  const codeLanguage = editor.isActive('codeBlock')
    ? editor.getAttributes('codeBlock')?.language || ''
    : '';

  return {
    focusTarget,
    canUndo: editor.can().undo(),
    canRedo: editor.can().redo(),
    headingLevel,
    isParagraph: editor.isActive('paragraph') && headingLevel === 0,
    isBold: editor.isActive('bold'),
    isItalic: editor.isActive('italic'),
    isUnderline: editor.isActive('underline'),
    isStrike: editor.isActive('strike'),
    isCode: editor.isActive('code'),
    isHighlight: editor.isActive('highlight'),
    isSubscript: editor.isActive('subscript'),
    isSuperscript: editor.isActive('superscript'),
    isLink: editor.isActive('link'),
    linkHref,
    selectedText,
    isBulletList: editor.isActive('bulletList'),
    isOrderedList: editor.isActive('orderedList'),
    isTaskList: editor.isActive('taskList'),
    isBlockquote: editor.isActive('blockquote'),
    isCodeBlock: editor.isActive('codeBlock'),
    codeLanguage,
    isTable: editor.isActive('table'),
    textAlign,
  };
}

function emitSelectionState(force = false) {
  const json = JSON.stringify(buildSelectionSnapshot());
  if (!force && json === lastSelectionJson) return;
  lastSelectionJson = json;
  host()?.onSelectionState?.(json);
}

function scrollCaretIntoView() {
  if (!editor || focusTarget !== 'body') return;
  requestAnimationFrame(() => {
    try {
      const { from } = editor.state.selection;
      const coords = editor.view.coordsAtPos(from);
      if (!coords) return;
      const vh = window.innerHeight || document.documentElement.clientHeight;
      const bottomPadding = 64;
      const topPadding = 24;
      if (coords.bottom > vh - bottomPadding) {
        window.scrollBy({
          top: coords.bottom - (vh - bottomPadding),
          behavior: 'auto',
        });
      } else if (coords.top < topPadding) {
        window.scrollBy({
          top: coords.top - topPadding,
          behavior: 'auto',
        });
      }
    } catch (_) {
      // ignore transient layout measurements
    }
  });
}

function buildExtensions(format, placeholder) {
  const list = [
    StarterKit.configure({
      codeBlock: false,
      horizontalRule: false,
      link: false,
      underline: false,
      heading: { levels: [1, 2, 3, 4] },
    }),
    Placeholder.configure({
      placeholder: placeholder || '在这里开始写正文…',
    }),
    Link.configure({
      openOnClick: false,
      autolink: true,
      HTMLAttributes: { class: 'bbs-link' },
    }),
    BbsCodeBlock.configure({
      lowlight,
      defaultLanguage: 'plaintext',
    }),
    HorizontalRule,
    BbsImage.configure({
      allowBase64: false,
    }),
    TaskList,
    TaskItem.configure({ nested: true }),
    Table.configure({ resizable: false }),
    TableRow,
    TableHeader,
    TableCell,
    Underline,
    TextAlign.configure({ types: ['heading', 'paragraph', 'image'] }),
    TextStyle,
    Color,
    Highlight.configure({ multicolor: true }),
    Subscript,
    Superscript,
    VideoEmbed,
  ];

  if (format === 'markdown') {
    list.push(
      Markdown.configure({
        html: true,
        tightLists: true,
        bulletListMarker: '-',
      })
    );
  }
  return list;
}

function prepareInitialContent(rawContent, format) {
  const content = rawContent || '';
  if (format === 'markdown') {
    return preprocessLegacyVideos(content);
  }
  return content;
}

function mountEditor({ format = 'markdown', content = '', readOnly = false, placeholder = '' }) {
  if (editor) {
    editor.destroy();
    editor = null;
  }
  editorMountEl.innerHTML = '';
  currentFormat = format === 'html' ? 'html' : 'markdown';
  isEditable = !readOnly;

  const prepared = prepareInitialContent(content, currentFormat);

  isApplyingExternal = true;
  editor = new Editor({
    element: editorMountEl,
    extensions: buildExtensions(currentFormat, placeholder),
    content: prepared,
    editable: isEditable,
    editorProps: {
      attributes: {
        class: 'tiptap-prose-content',
        spellcheck: 'false',
      },
      handleDOMEvents: {
        compositionstart: () => {
          isEditorComposing = true;
          return false;
        },
        compositionend: () => {
          isEditorComposing = false;
          scheduleDocumentEmit();
          return false;
        },
        touchstart: () => {
          host()?.onCanvasTap?.();
          return false;
        },
      },
    },
    onFocus: () => {
      focusTarget = 'body';
      emitSelectionState(true);
      scrollCaretIntoView();
    },
    onBlur: () => {
      if (document.activeElement !== titleEl) {
        focusTarget = 'none';
        emitSelectionState(false);
      }
    },
    onSelectionUpdate: () => {
      emitSelectionState(false);
      scrollCaretIntoView();
    },
    onTransaction: () => {
      emitSelectionState(false);
    },
    onUpdate: () => {
      if (isApplyingExternal) return;
      scheduleDocumentEmit();
      emitSelectionState(false);
      scrollCaretIntoView();
    },
  });

  setTimeout(() => {
    isApplyingExternal = false;
    emitSelectionState(true);
  }, 16);
}

function applyTheme(theme) {
  if (!theme || typeof theme !== 'object') return;
  const root = document.documentElement;
  const map = {
    canvas: '--canvas',
    tile: '--tile',
    tileSoft: '--tile-soft',
    line: '--line',
    lineStrong: '--line-strong',
    textPrimary: '--text-primary',
    textSecondary: '--text-secondary',
    textMuted: '--text-muted',
    accent: '--accent',
    accentSoft: '--accent-soft',
    codeBackground: '--code-bg',
    quoteBar: '--quote-bar',
    danger: '--danger',
  };
  for (const [k, cssVar] of Object.entries(map)) {
    if (theme[k]) root.style.setProperty(cssVar, theme[k]);
  }
  root.setAttribute('data-theme', theme.isDark ? 'dark' : 'light');
}

function updateImageByUploadId(uploadId, updater) {
  if (!editor || !uploadId) return false;
  const { state, view } = editor;
  let foundPos = -1;
  let foundNode = null;
  state.doc.descendants((node, pos) => {
    if (foundPos >= 0) return false;
    if (node.type.name === 'image' && node.attrs.uploadId === uploadId) {
      foundPos = pos;
      foundNode = node;
      return false;
    }
    return true;
  });
  if (foundPos < 0 || !foundNode) return false;
  const nextAttrs = updater(foundNode.attrs);
  const tr = state.tr;
  if (nextAttrs === null) {
    tr.delete(foundPos, foundPos + foundNode.nodeSize);
  } else {
    tr.setNodeMarkup(foundPos, undefined, nextAttrs);
  }
  view.dispatch(tr);
  emitDocumentNow(false);
  return true;
}

function updateNodeAtPos(pos, expectedType, patch) {
  if (!editor || typeof pos !== 'number' || pos < 0) return false;
  const { state, view } = editor;
  const node = state.doc.nodeAt(pos);
  if (!node || (expectedType && node.type.name !== expectedType)) return false;
  const tr = state.tr.setNodeMarkup(pos, undefined, { ...node.attrs, ...patch });
  view.dispatch(tr);
  emitDocumentNow(false);
  emitSelectionState(true);
  return true;
}

function deleteNodeAtPos(pos) {
  if (!editor || typeof pos !== 'number' || pos < 0) return false;
  const { state, view } = editor;
  const node = state.doc.nodeAt(pos);
  if (!node) return false;
  const tr = state.tr.delete(pos, pos + node.nodeSize);
  view.dispatch(tr);
  emitDocumentNow(false);
  emitSelectionState(true);
  return true;
}

// Wire Title DOM events
if (titleEl) {
  titleEl.addEventListener('compositionstart', () => {
    isTitleComposing = true;
  });
  titleEl.addEventListener('compositionend', () => {
    isTitleComposing = false;
    autoResizeTitle();
    emitDocumentNow(false);
  });
  titleEl.addEventListener('input', () => {
    const cleaned = titleEl.value.replace(/[\r\n]+/g, ' ');
    if (cleaned !== titleEl.value) {
      const start = titleEl.selectionStart;
      titleEl.value = cleaned;
      if (typeof start === 'number') {
        titleEl.setSelectionRange(start, start);
      }
    }
    autoResizeTitle();
    if (!isTitleComposing) {
      scheduleDocumentEmit();
    }
  });
  titleEl.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.isComposing && !isTitleComposing) {
      event.preventDefault();
      if (editor) {
        editor.commands.focus('start');
      }
    }
  });
  titleEl.addEventListener('focus', () => {
    focusTarget = 'title';
    host()?.onCanvasTap?.();
    emitSelectionState(true);
  });
  titleEl.addEventListener('blur', () => {
    if (focusTarget === 'title') {
      focusTarget = 'none';
      emitSelectionState(false);
    }
  });
}

if (metaStripEl) {
  metaStripEl.addEventListener('click', (event) => {
    event.preventDefault();
    host()?.onMetaStripClick?.();
  });
}

if (canvasTailEl) {
  canvasTailEl.addEventListener('click', () => {
    host()?.onCanvasTap?.();
    if (editor && isEditable) {
      editor.commands.focus('end');
      scrollCaretIntoView();
    }
  });
}

window.addEventListener('resize', () => {
  autoResizeTitle();
  scrollCaretIntoView();
});

window.IgngEditor = {
  init(configJson) {
    const cfg = typeof configJson === 'string' ? JSON.parse(configJson) : configJson || {};
    if (cfg.theme) applyTheme(cfg.theme);
    if (titleEl) {
      titleEl.placeholder = cfg.titlePlaceholder || '输入文章标题…';
      titleEl.readOnly = Boolean(cfg.readOnly);
      titleEl.value = (cfg.title || '').replace(/[\r\n]+/g, ' ');
      autoResizeTitle();
    }
    if (typeof cfg.metaSummary === 'string') {
      window.IgngEditor.setMetaSummary(cfg.metaSummary);
    }
    mountEditor({
      format: cfg.format || 'markdown',
      content: cfg.content || '',
      readOnly: Boolean(cfg.readOnly),
      placeholder: cfg.placeholder || '在这里开始写正文…',
    });
  },

  setDocument(docJson) {
    const doc = typeof docJson === 'string' ? JSON.parse(docJson) : docJson || {};
    const nextFormat = doc.format === 'html' ? 'html' : 'markdown';
    const nextTitle = (doc.title ?? '').replace(/[\r\n]+/g, ' ');
    const nextContent = doc.content ?? '';
    const nextReadOnly = typeof doc.readOnly === 'boolean' ? doc.readOnly : !isEditable;

    if (titleEl && titleEl.value !== nextTitle) {
      titleEl.value = nextTitle;
      titleEl.readOnly = nextReadOnly;
      autoResizeTitle();
    }

    if (!editor || nextFormat !== currentFormat) {
      mountEditor({ format: nextFormat, content: nextContent, readOnly: nextReadOnly });
      return;
    }

    isEditable = !nextReadOnly;
    editor.setEditable(isEditable);

    const prepared = prepareInitialContent(nextContent, currentFormat);
    isApplyingExternal = true;
    try {
      editor.commands.setContent(prepared, { emitUpdate: false });
    } catch (_) {
      editor.commands.setContent(prepared, false);
    }
    setTimeout(() => {
      isApplyingExternal = false;
      emitSelectionState(true);
    }, 16);
  },

  setTitle(title) {
    if (!titleEl) return;
    const cleaned = String(title || '').replace(/[\r\n]+/g, ' ');
    if (titleEl.value !== cleaned) {
      titleEl.value = cleaned;
      autoResizeTitle();
    }
  },

  setMetaSummary(summary) {
    if (!metaStripEl || !metaStripTextEl) return;
    const text = String(summary || '').trim();
    if (!text) {
      metaStripEl.hidden = true;
    } else {
      metaStripTextEl.textContent = text;
      metaStripEl.hidden = false;
    }
  },

  setTheme(themeJson) {
    const theme = typeof themeJson === 'string' ? JSON.parse(themeJson) : themeJson;
    applyTheme(theme);
  },

  flush() {
    const snapshot = emitDocumentNow(true);
    return JSON.stringify(snapshot || { title: '', content: '', contentLength: 0, plainLength: 0, seq: contentSeq });
  },

  exec(command, payloadJson) {
    if (!editor) return;
    const payload =
      payloadJson && typeof payloadJson === 'string'
        ? JSON.parse(payloadJson)
        : payloadJson || {};

    switch (command) {
      case 'undo':
        editor.chain().focus().undo().run();
        break;
      case 'redo':
        editor.chain().focus().redo().run();
        break;
      case 'paragraph':
        editor.chain().focus().setParagraph().run();
        break;
      case 'h1':
        editor.chain().focus().toggleHeading({ level: 1 }).run();
        break;
      case 'h2':
        editor.chain().focus().toggleHeading({ level: 2 }).run();
        break;
      case 'h3':
        editor.chain().focus().toggleHeading({ level: 3 }).run();
        break;
      case 'h4':
        editor.chain().focus().toggleHeading({ level: 4 }).run();
        break;
      case 'bold':
        editor.chain().focus().toggleBold().run();
        break;
      case 'italic':
        editor.chain().focus().toggleItalic().run();
        break;
      case 'underline':
        editor.chain().focus().toggleUnderline().run();
        break;
      case 'strike':
        editor.chain().focus().toggleStrike().run();
        break;
      case 'code':
        editor.chain().focus().toggleCode().run();
        break;
      case 'highlight':
        editor.chain().focus().toggleHighlight().run();
        break;
      case 'subscript':
        editor.chain().focus().toggleSubscript().run();
        break;
      case 'superscript':
        editor.chain().focus().toggleSuperscript().run();
        break;
      case 'alignLeft':
        editor.chain().focus().setTextAlign('left').run();
        break;
      case 'alignCenter':
        editor.chain().focus().setTextAlign('center').run();
        break;
      case 'alignRight':
        editor.chain().focus().setTextAlign('right').run();
        break;
      case 'alignJustify':
        editor.chain().focus().setTextAlign('justify').run();
        break;
      case 'bulletList':
        editor.chain().focus().toggleBulletList().run();
        break;
      case 'orderedList':
        editor.chain().focus().toggleOrderedList().run();
        break;
      case 'taskList':
        editor.chain().focus().toggleTaskList().run();
        break;
      case 'blockquote':
        editor.chain().focus().toggleBlockquote().run();
        break;
      case 'codeBlock':
        editor.chain().focus().toggleCodeBlock().run();
        break;
      case 'horizontalRule':
        editor.chain().focus().setHorizontalRule().run();
        break;
      case 'clearFormat':
        editor.chain().focus().unsetAllMarks().clearNodes().run();
        break;
      case 'setLink': {
        const href = String(payload.href || '').trim();
        const text = String(payload.text || '').trim();
        if (!href) {
          editor.chain().focus().extendMarkRange('link').unsetLink().run();
        } else {
          const { from, to } = editor.state.selection;
          if (from === to && !editor.isActive('link')) {
            const label = text || href;
            editor
              .chain()
              .focus()
              .insertContent({
                type: 'text',
                text: label,
                marks: [{ type: 'link', attrs: { href } }],
              })
              .run();
          } else if (text && text !== editor.state.doc.textBetween(from, to, ' ')) {
            editor
              .chain()
              .focus()
              .extendMarkRange('link')
              .insertContent({
                type: 'text',
                text,
                marks: [{ type: 'link', attrs: { href } }],
              })
              .run();
          } else {
            editor.chain().focus().extendMarkRange('link').setLink({ href }).run();
          }
        }
        break;
      }
      case 'unsetLink':
        editor.chain().focus().extendMarkRange('link').unsetLink().run();
        break;
      case 'insertTable': {
        const rows = Math.max(2, Math.min(12, Number(payload.rows) || 3));
        const cols = Math.max(2, Math.min(8, Number(payload.cols) || 3));
        editor.chain().focus().insertTable({ rows, cols, withHeaderRow: true }).run();
        break;
      }
      case 'addRowBefore':
        editor.chain().focus().addRowBefore().run();
        break;
      case 'addRowAfter':
        editor.chain().focus().addRowAfter().run();
        break;
      case 'addColumnBefore':
        editor.chain().focus().addColumnBefore().run();
        break;
      case 'addColumnAfter':
        editor.chain().focus().addColumnAfter().run();
        break;
      case 'deleteRow':
        editor.chain().focus().deleteRow().run();
        break;
      case 'deleteColumn':
        editor.chain().focus().deleteColumn().run();
        break;
      case 'deleteTable':
        editor.chain().focus().deleteTable().run();
        break;
      case 'insertUploadingImage': {
        const uploadId = String(payload.uploadId || '');
        const alt = String(payload.alt || '');
        if (!uploadId) break;
        editor
          .chain()
          .focus()
          .insertContent([
            {
              type: 'image',
              attrs: { src: '', alt, uploadId, uploadFailed: false },
            },
            { type: 'paragraph' },
          ])
          .run();
        break;
      }
      case 'resolveImageUpload': {
        const uploadId = String(payload.uploadId || '');
        const src = String(payload.src || '');
        const alt = payload.alt != null ? String(payload.alt) : undefined;
        updateImageByUploadId(uploadId, (attrs) => ({
          ...attrs,
          src,
          alt: alt !== undefined ? alt : attrs.alt,
          uploadId: null,
          uploadFailed: false,
        }));
        break;
      }
      case 'failImageUpload': {
        const uploadId = String(payload.uploadId || '');
        updateImageByUploadId(uploadId, (attrs) => ({
          ...attrs,
          uploadFailed: true,
        }));
        break;
      }
      case 'retryImageUpload': {
        const uploadId = String(payload.uploadId || '');
        updateImageByUploadId(uploadId, (attrs) => ({
          ...attrs,
          uploadFailed: false,
        }));
        break;
      }
      case 'removeFailedUpload': {
        const uploadId = String(payload.uploadId || '');
        updateImageByUploadId(uploadId, () => null);
        break;
      }
      case 'insertImage': {
        const src = String(payload.src || '').trim();
        if (!src) break;
        const alt = String(payload.alt || '');
        editor
          .chain()
          .focus()
          .insertContent([
            { type: 'image', attrs: { src, alt } },
            { type: 'paragraph' },
          ])
          .run();
        break;
      }
      case 'updateImageAt': {
        const patch = {};
        if (typeof payload.src === 'string' && payload.src.trim()) patch.src = payload.src.trim();
        if (typeof payload.alt === 'string') patch.alt = payload.alt;
        if (typeof payload.align === 'string') patch['data-align'] = payload.align;
        patch.uploadId = null;
        patch.uploadFailed = false;
        updateNodeAtPos(Number(payload.pos), 'image', patch);
        break;
      }
      case 'insertVideo': {
        const src = String(payload.src || '').trim();
        if (!src) break;
        const title = String(payload.title || '').trim();
        editor
          .chain()
          .focus()
          .insertContent([
            { type: 'videoEmbed', attrs: { src, title } },
            { type: 'paragraph' },
          ])
          .run();
        break;
      }
      case 'updateVideoAt': {
        const patch = {};
        if (typeof payload.src === 'string' && payload.src.trim()) patch.src = payload.src.trim();
        if (typeof payload.title === 'string') patch.title = payload.title.trim();
        updateNodeAtPos(Number(payload.pos), 'videoEmbed', patch);
        break;
      }
      case 'setCodeLanguageAt': {
        const lang = String(payload.language || '').trim();
        const pos = Number(payload.pos);
        if (pos >= 0) {
          updateNodeAtPos(pos, 'codeBlock', { language: lang || 'plaintext' });
        } else {
          editor.chain().focus().updateAttributes('codeBlock', { language: lang || 'plaintext' }).run();
        }
        break;
      }
      case 'deleteNodeAt':
        deleteNodeAtPos(Number(payload.pos));
        break;
      case 'focusBody':
        editor.commands.focus();
        break;
      case 'focusEnd':
        editor.commands.focus('end');
        break;
      case 'blur':
        titleEl?.blur();
        editor.commands.blur();
        break;
      default:
        break;
    }

    emitSelectionState(true);
    scrollCaretIntoView();
  },
};

// Notify Kotlin host as soon as bundle initializes
if (host()?.onReady) {
  host().onReady();
}
