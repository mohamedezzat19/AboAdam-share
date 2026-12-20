package com.aboezzat.share;

/** Best-effort dismissal of obstructive consent/login prompts without bypassing authentication. */
final class BrowserOverlayDismissal {
    private BrowserOverlayDismissal() {}

    static String script() {
        return "(function(){try{" +
                "var norm=function(s){return (s||'').replace(/\\s+/g,' ').trim().toLowerCase();};" +
                "var nodes=document.querySelectorAll('[role=dialog],[aria-modal=true],[class*=modal i],[class*=overlay i],[class*=popup i]');" +
                "for(var i=0;i<nodes.length;i++){" +
                "var box=nodes[i],r=box.getBoundingClientRect(),st=getComputedStyle(box);" +
                "if(!r.width||!r.height||st.display==='none'||st.visibility==='hidden')continue;" +
                "if(r.width<Math.min(220,innerWidth*.35)||r.height<55)continue;" +
                "var buttons=box.querySelectorAll('button,[role=button],a[aria-label], [title]');" +
                "for(var j=0;j<buttons.length;j++){" +
                "var b=buttons[j],label=norm((b.getAttribute('aria-label')||'')+' '+(b.getAttribute('title')||'')+' '+(b.innerText||b.textContent||''));" +
                "if(/^(close|dismiss|not now|maybe later|skip|إغلاق|اغلاق|ليس الآن|لاحقاً|تخطي|×|✕|x)$/.test(label)){" +
                "b.click();break;}" +
                "}" +
                "}" +
                "}catch(e){}})();";
    }
}
