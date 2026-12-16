<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="403.title"/></#assign>
<#assign pageHint><@s.text name="manage.403.hint"/></#assign>
<@errorPage code=403 title=pageTitle menu="manage" area="manage" hint=pageHint>
    <p><@s.text name="manage.403.body"/></p>
</@errorPage>
