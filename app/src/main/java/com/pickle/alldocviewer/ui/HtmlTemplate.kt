package com.pickle.alldocviewer.ui

import com.pickle.alldocviewer.core.HtmlDoc

/** Builds the full HTML document (styles + scripts) used by the reader WebView. */
object HtmlTemplate {

    fun render(doc: HtmlDoc, fontPx: Int, dark: Boolean): String {
        return buildString(doc.bodyHtml.length + 12_000) {
            append("<!DOCTYPE html><html lang=\"ko\"><head>")
            append("<meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">")
            append("<style>").append(CSS).append("</style></head>")
            append("<body class=\"").append(if (dark) "dark" else "light")
            append("\" style=\"--base:").append(fontPx).append("px\">")
            append("<main id=\"omni-content\">").append(doc.bodyHtml).append("</main>")
            append("<script>").append(JS).append("</script>")
            append("</body></html>")
        }
    }

    private val CSS = """
:root{
  --fg:#1b1c22; --bg:#fdfcff; --card:#f4f5fa; --muted:#5d6170;
  --accent:#3554d1; --line:#e1e3ea; --code:#f3f4f8; --hit:#ffe28a; --hr:#e6e8ef;
}
body.dark{
  --fg:#e6e6ec; --bg:#101216; --card:#191c22; --muted:#9fa4b2;
  --accent:#aec2ff; --line:#2b2f39; --code:#191c22; --hit:#8a6a00; --hr:#2b2f39;
}
*{box-sizing:border-box;}
html{-webkit-text-size-adjust:100%;text-size-adjust:100%;}
body{
  margin:0; background:var(--bg); color:var(--fg);
  font-family:-apple-system,BlinkMacSystemFont,"Noto Sans KR","Apple SD Gothic Neo","Malgun Gothic","Segoe UI",system-ui,sans-serif;
  font-size:var(--base,17px); line-height:1.74; letter-spacing:-0.003em;
  overflow-wrap:anywhere; word-break:normal;
}
main{max-width:900px;margin:0 auto;padding:18px 18px 120px;}
@media (min-width:700px){ main{padding:28px 32px 120px;} }
p{margin:0 0 .62em;}
p.blank{margin:0;height:.7em;}
h1,h2,h3,h4,h5,h6{line-height:1.32;font-weight:700;margin:1.5em 0 .55em;letter-spacing:-0.02em;}
h1{font-size:1.62em;margin-top:.2em;}
h2{font-size:1.34em;border-bottom:1px solid var(--line);padding-bottom:.25em;}
h3{font-size:1.16em;}
h4{font-size:1.04em;}
h5,h6{font-size:1em;color:var(--muted);}
h1:first-child,h2:first-child,h3:first-child{margin-top:.1em;}
a{color:var(--accent);text-decoration:none;border-bottom:1px solid var(--line);}
strong{font-weight:700;}
ul,ol{margin:.3em 0 .9em;padding-left:1.45em;}
li{margin:.18em 0;}
li.task{list-style:none;margin-left:-1.1em;}
blockquote{margin:.9em 0;padding:.65em 1em;border-left:3px solid var(--accent);background:var(--card);border-radius:0 12px 12px 0;color:var(--muted);}
blockquote p:last-child{margin-bottom:0;}
hr{border:none;border-top:1px solid var(--hr);margin:1.6em 0;}
img{max-width:100%;height:auto;border-radius:8px;}
.table-wrap{overflow-x:auto;-webkit-overflow-scrolling:touch;margin:.9em 0;border:1px solid var(--line);border-radius:12px;}
table.grid{border-collapse:collapse;width:100%;font-size:.92em;background:var(--bg);}
table.grid th,table.grid td{border-bottom:1px solid var(--line);border-right:1px solid var(--line);padding:8px 11px;vertical-align:top;white-space:pre-wrap;min-width:3.5em;}
table.grid th:last-child,table.grid td:last-child{border-right:none;}
table.grid tr:last-child td,table.grid tr:last-child th{border-bottom:none;}
table.grid thead th,table.grid tr:first-child th{background:var(--card);font-weight:700;position:sticky;top:0;}
table.grid td.num,table.grid th.num{text-align:right;font-variant-numeric:tabular-nums;}
table.grid th.row-head{background:var(--card);color:var(--muted);font-size:.82em;width:3.2em;text-align:right;font-variant-numeric:tabular-nums;}
table.grid.dense th,table.grid.dense td{padding:5px 8px;font-size:.9em;}
caption{caption-side:top;text-align:left;padding:8px 10px;color:var(--muted);font-size:.9em;}
pre.code{background:var(--code);border:1px solid var(--line);border-radius:12px;padding:12px 14px;overflow-x:auto;font-size:.86em;line-height:1.55;margin:.8em 0;}
pre.code code{font-family:"JetBrains Mono","D2Coding",ui-monospace,SFMono-Regular,Menlo,Consolas,monospace;white-space:pre;}
pre.numbered{counter-reset:ln;padding-left:0;}
pre.numbered .line{display:block;padding-left:3.4em;position:relative;min-height:1.55em;white-space:pre;}
pre.numbered .line::before{counter-increment:ln;content:counter(ln);position:absolute;left:0;width:2.6em;text-align:right;color:var(--muted);opacity:.65;user-select:none;}
code{background:var(--code);border-radius:5px;padding:.08em .35em;font-size:.9em;font-family:"JetBrains Mono","D2Coding",ui-monospace,Menlo,Consolas,monospace;}
.notice{color:var(--muted);background:var(--card);border:1px dashed var(--line);padding:10px 12px;border-radius:10px;font-size:.9em;margin:.9em 0;}
.img-placeholder{display:inline-block;color:var(--muted);background:var(--card);border:1px solid var(--line);padding:1px 7px;border-radius:6px;font-size:.84em;}
.muted{color:var(--muted);}
/* Presentation slides */
.slide{border:1px solid var(--line);border-radius:16px;background:var(--card);padding:18px 20px;margin:16px 0;}
.slide-num{font-size:.68em;letter-spacing:.16em;color:var(--accent);font-weight:700;}
.slide-title{margin:.2em 0 .6em;font-size:1.16em;border:none;padding:0;}
.slide-body p{margin:.25em 0;}
.slide-notes{margin-top:.9em;padding:10px 12px;border-radius:10px;background:var(--bg);border:1px dashed var(--line);font-size:.9em;color:var(--muted);}
.slide-notes p{margin:.2em 0 0;}
/* Sheets */
.sheet-title{font-size:1.2em;margin-top:.2em;}
.sheet-grid{min-width:min(100%,640px);}
.section-sep{height:14px;}
.epub-chapter{margin-bottom:2.2em;}
.chapter-title{border-bottom:none;padding:0;}
.doc-h-1,.doc-h-2,.doc-h-3{scroll-margin-top:12px;}
mark.omni-hit{background:var(--hit);color:#1a1a1a;border-radius:2px;padding:0 1px;}
mark.omni-hit.omni-current{background:#ff9d2e;outline:2px solid #ff7a00;}
::selection{background:rgba(90,120,255,.28);}
""".trimIndent()

    private val JS = """
(function(){
  window.__omniHits = [];
  window.__omniIdx = -1;
  function root(){ return document.getElementById('omni-content') || document.body; }
  window.omniSetScale = function(px){
    document.body.style.setProperty('--base', px + 'px');
  };
  window.omniGoto = function(id){
    var el = document.getElementById(id);
    if (el) { el.scrollIntoView({block:'start', behavior:'auto'}); }
  };
  window.omniTab = function(id){
    var sections = document.querySelectorAll('section.sheet');
    for (var i=0;i<sections.length;i++){
      sections[i].style.display = (sections[i].id === id) ? '' : 'none';
    }
    window.scrollTo(0,0);
  };
  window.omniClear = function(){
    var marks = document.querySelectorAll('mark.omni-hit');
    for (var i=0;i<marks.length;i++){
      var m = marks[i];
      var t = document.createTextNode(m.textContent);
      if (m.parentNode) m.parentNode.replaceChild(t, m);
    }
    root().normalize();
    window.__omniHits = [];
    window.__omniIdx = -1;
  };
  window.omniFind = function(q){
    window.omniClear();
    if (!q) return 0;
    var needle = String(q).toLowerCase();
    var walker = document.createTreeWalker(root(), NodeFilter.SHOW_TEXT, null, false);
    var nodes = [];
    var node;
    while ((node = walker.nextNode())) {
      var parent = node.parentNode ? node.parentNode.nodeName : '';
      if (parent === 'SCRIPT' || parent === 'STYLE') continue;
      if (node.nodeValue && node.nodeValue.toLowerCase().indexOf(needle) >= 0) nodes.push(node);
    }
    var escaped = null;
    var lower = null;
    for (var i=0;i<nodes.length;i++){
      var textNode = nodes[i];
      var text = textNode.nodeValue;
      lower = text.toLowerCase();
      var frag = document.createDocumentFragment();
      var last = 0;
      var pos = lower.indexOf(needle);
      while (pos >= 0) {
        if (pos > last) frag.appendChild(document.createTextNode(text.slice(last, pos)));
        var mk = document.createElement('mark');
        mk.className = 'omni-hit';
        mk.textContent = text.slice(pos, pos + needle.length);
        frag.appendChild(mk);
        last = pos + needle.length;
        pos = lower.indexOf(needle, last);
      }
      if (last < text.length) frag.appendChild(document.createTextNode(text.slice(last)));
      if (textNode.parentNode) textNode.parentNode.replaceChild(frag, textNode);
    }
    window.__omniHits = Array.prototype.slice.call(root().querySelectorAll('mark.omni-hit'));
    window.__omniIdx = window.__omniHits.length ? 0 : -1;
    window.omniFocus();
    return window.__omniHits.length;
  };
  window.omniFocus = function(){
    for (var i=0;i<window.__omniHits.length;i++) window.__omniHits[i].classList.remove('omni-current');
    if (window.__omniIdx >= 0 && window.__omniHits[window.__omniIdx]) {
      var el = window.__omniHits[window.__omniIdx];
      el.classList.add('omni-current');
      el.scrollIntoView({block:'center', behavior:'auto'});
      return window.__omniIdx + 1;
    }
    return 0;
  };
  window.omniNext = function(){
    if (!window.__omniHits.length) return 0;
    window.__omniIdx = (window.__omniIdx + 1) % window.__omniHits.length;
    return window.omniFocus();
  };
  window.omniPrev = function(){
    if (!window.__omniHits.length) return 0;
    window.__omniIdx = (window.__omniIdx - 1 + window.__omniHits.length) % window.__omniHits.length;
    return window.omniFocus();
  };
})();
""".trimIndent()
}
