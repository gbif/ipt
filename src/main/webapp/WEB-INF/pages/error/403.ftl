<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.title"/></#assign>
<#assign pageHint><@s.text name="403.hint"/></#assign>
<@errorPage code=403 title=pageTitle hint=pageHint>
    <p><@s.text name="403.body"/></p>
</@errorPage>
