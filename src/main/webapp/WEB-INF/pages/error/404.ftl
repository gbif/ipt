<#ftl output_format="HTML">
<#include "/WEB-INF/pages/macros/error_page.ftl"/>
<#assign pageTitle><@s.text name="404.title"/></#assign>
<#-- an unknown address in the manage or admin area keeps that area's menu item and way back (#3374) -->
<#assign pageArea = (area)!"home"/>
<@errorPage code=404 title=pageTitle menu=pageArea area=pageArea>
    <p><@s.text name="404.body"/></p>
</@errorPage>
