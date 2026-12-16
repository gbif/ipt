<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="405.title"/></#assign>
<#assign pageHint><@s.text name="405.hint"/></#assign>
<@errorPage code=405 title=pageTitle hint=pageHint>
    <p><@s.text name="405.body"/></p>
</@errorPage>
