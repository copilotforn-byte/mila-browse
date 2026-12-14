package com.milagrobrowser.app

/** Consistent per-profile page-lightening rules, injected into every tab by one engine. */
internal object BrowserProfileResumePolicy {
    /** A live/loading/renderer-blocked WebView must never be re-navigated on task resume. */
    fun shouldLoadFallback(renderedUrl: String?, isLoading: Boolean, rendererUnresponsive: Boolean): Boolean {
        val blank = renderedUrl.isNullOrBlank() || renderedUrl == "about:blank"
        return blank && !isLoading && !rendererUnresponsive
    }

    /** Do not snapshot a changing or blocked document as if it were a stable page. */
    fun shouldSnapshotTab(expectedUrl: String, isLoading: Boolean, rendererUnresponsive: Boolean): Boolean =
        expectedUrl.isNotBlank() && !isLoading && !rendererUnresponsive
}

internal object WebsiteOptimizationEngine {
    private fun quoteJavaScriptString(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> { append('\\'); append('\\') }
                '"' -> { append('\\'); append('"') }
                '\b' -> { append('\\'); append('b') }
                '\u000C' -> { append('\\'); append('f') }
                '\n' -> { append('\\'); append('n') }
                '\r' -> { append('\\'); append('r') }
                '\t' -> { append('\\'); append('t') }
                else -> if (char.code < 0x20) {
                    append('\\'); append('u'); append(char.code.toString(16).padStart(4, '0'))
                } else append(char)
            }
        }
        append('"')
    }

    fun script(options: BrowserOptions): String {
        val css = buildString {
            if (options.lightweightPages || options.reduceMotion) {
                append("html{scroll-behavior:auto!important}*,*::before,*::after{animation:none!important;animation-duration:0s!important;animation-iteration-count:1!important}")
            }
            if (options.lightweightPages || options.removeTransitions) {
                append("*,*::before,*::after{transition:none!important;transition-duration:0s!important;scroll-behavior:auto!important}")
            }
            if (options.lightweightPages || options.removeVisualEffects) {
                append("*,*::before,*::after{filter:none!important;backdrop-filter:none!important;-webkit-backdrop-filter:none!important;box-shadow:none!important;text-shadow:none!important;background-attachment:scroll!important}")
            }
            if (options.lightweightPages) {
                append("img,video,iframe{box-shadow:none!important;filter:none!important}video{animation:none!important;transition:none!important}")
            }
        }
        val quotedCss = quoteJavaScriptString(css)
        val disableCss = options.disableWebsiteCss
        return """(function(){try{
            var disabled=$disableCss;
            var selector='link[rel~="stylesheet"],style:not(#mila-page-optimization)';
            function disableNode(node){
              if(!node||node.nodeType!==1||!node.matches||!node.matches(selector))return;
              if(!node.hasAttribute('data-mila-css-state')){
                node.setAttribute('data-mila-css-state','1');
                node.setAttribute('data-mila-old-media',node.media||'');
                node.setAttribute('data-mila-old-disabled',node.disabled?'1':'0');
              }
              node.disabled=true;
              node.media='not all';
            }
            function setSheets(turnOff){
              document.querySelectorAll(selector).forEach(function(node){
                if(turnOff){disableNode(node);}
                else if(node.hasAttribute('data-mila-css-state')){
                  node.disabled=node.getAttribute('data-mila-old-disabled')==='1';
                  node.media=node.getAttribute('data-mila-old-media')||'';
                  node.removeAttribute('data-mila-css-state');
                  node.removeAttribute('data-mila-old-media');
                  node.removeAttribute('data-mila-old-disabled');
                }
              });
            }
            if(window.__milaCssObserver){window.__milaCssObserver.disconnect();window.__milaCssObserver=null;}
            if(disabled){setSheets(true);window.__milaCssObserver=new MutationObserver(function(records){records.forEach(function(r){r.addedNodes.forEach(function(n){if(n.nodeType===1){disableNode(n);if(n.querySelectorAll)n.querySelectorAll(selector).forEach(disableNode);}});});});window.__milaCssObserver.observe(document.documentElement||document,{childList:true,subtree:true});}
            else {setSheets(false);}
            var style=document.getElementById('mila-page-optimization');
            if(!$quotedCss.length){if(style)style.remove();return;}
            if(!style){style=document.createElement('style');style.id='mila-page-optimization';(document.head||document.documentElement).appendChild(style);}
            style.textContent=$quotedCss;
          }catch(e){}})()""".trimIndent()
    }
}
