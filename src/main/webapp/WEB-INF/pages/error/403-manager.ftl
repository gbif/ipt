<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.manager.title"/></#assign>
<#assign pageHint><@s.text name="403.manager.hint"/></#assign>
<@errorPage code=403 title=pageTitle hint=pageHint>
    <p><@s.text name="403.manager.body"/></p>
</@errorPage>
