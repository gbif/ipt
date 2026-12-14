<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.manager.title"/></#assign>
<@errorPage code=403 title=pageTitle>
    <p><@s.text name="403.manager.body"/></p>
    <p><@s.text name="403.manager.hint"/></p>
</@errorPage>
