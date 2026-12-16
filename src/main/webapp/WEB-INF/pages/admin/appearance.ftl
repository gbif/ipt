<#ftl output_format="HTML">
<#-- @ftlvariable name="" type="org.gbif.ipt.action.admin.AppearanceAction" -->
<#include "/WEB-INF/pages/inc/header.ftl">
<title><@s.text name="admin.home.manageUI"/></title>
<link rel="stylesheet" href="${baseURL}/styles/overview.css">
<link rel="stylesheet" href="${baseURL}/styles/appearance.css">
<script src="${baseURL}/js/appearance.js"></script>

<#assign currentMenu = "admin"/>
<#include "/WEB-INF/pages/inc/menu.ftl">
<#include "/WEB-INF/pages/macros/icon.ftl"/>
<#import "/WEB-INF/pages/macros/ipt_logo.ftl" as iptLogo>

<#-- a scheme as data attributes, read by js/appearance.js when its button is pressed -->
<#macro schemeData cs>data-primary-color="${cs.primaryColor}" data-navbar-link-color="${cs.navbarLinkColor}" data-navbar-active-tab-color="${cs.navbarActiveTabColor}" data-link-color="${cs.linkColor}"</#macro>

<#-- a scheme button: the white bar with the logo, its menu text and current page marker, then the button and link colours -->
<#macro schemeButton key cs isDefault=false>
    <button type="button" class="ap-scheme" data-scheme="${key}" <@schemeData cs/> aria-pressed="false">
        <span class="ap-scheme-bar" style="color:${cs.navbarLinkColor}">
            <span class="ap-scheme-logo"></span>
            <span class="ap-scheme-menu">Aa</span>
            <span class="ap-scheme-tab" style="background:${cs.navbarActiveTabColor}"></span>
        </span>
        <span class="ap-scheme-page"><span class="ap-scheme-btn" style="background:${cs.primaryColor}"></span><span class="ap-scheme-link" style="background:${cs.linkColor}"></span></span>
        <span class="ap-scheme-name"><@s.text name="admin.uiManagement.scheme.${key}"/><#if isDefault> <span class="ap-scheme-default"><@s.text name="admin.uiManagement.scheme.default"/></span></#if></span>
    </button>
</#macro>

<#-- one colour: the label, where it is used, a picker and a hex field, and its contrast checks (filled in by js) -->
<#macro colourRow field value checks="">
    <div class="ap-row" data-field="${field}" data-checks="${checks}">
        <div class="ap-row-text">
            <label for="${field}-hex" class="ap-label"><@s.text name="admin.uiManagement.${field}"/></label>
            <div class="ap-where"><@s.text name="admin.uiManagement.${field}.where"/></div>
        </div>
        <div class="ap-row-input">
            <div class="ap-pick">
                <input type="color" class="ap-swatch" id="${field}-picker" value="${(value?matches('#[0-9a-fA-F]{6}'))?then(value?lower_case, '#000000')}" aria-label="<@s.text name='admin.uiManagement.${field}'/>">
                <input type="text" class="form-control form-control-sm ap-hex" id="${field}-hex" name="colorScheme.${field}" value="${value}" maxlength="7" spellcheck="false" autocomplete="off">
            </div>
            <@s.fielderror cssClass="invalid-feedback d-block list-unstyled my-1" fieldName="colorScheme.${field}"/>
            <div class="ap-checks" aria-live="polite"></div>
        </div>
    </div>
</#macro>

<div class="container px-0">
    <#include "/WEB-INF/pages/inc/action_alerts.ftl">
</div>

<form id="appearance-form" action="appearance.do" method="post" enctype="multipart/form-data" novalidate
      data-test-mode="${isTest?c}"
      data-text-navbar="<@s.text name='admin.uiManagement.contrast.navbar'/>"
      data-text-stripes="<@s.text name='admin.uiManagement.contrast.stripes'/>"
      data-text-white="<@s.text name='admin.uiManagement.contrast.white'/>"
      data-text-low="<@s.text name='admin.uiManagement.contrast.low'/>"
      data-text-invalid="<@s.text name='admin.uiManagement.error.colour'/>"
      data-text-logo-type="<@s.text name='validation.logo.type'/>"
      data-text-leave="<@s.text name='admin.uiManagement.savebar.leave'/>">
    <input type="hidden" name="removeLogo" id="removeLogo" value="false">
    <#-- icons for the contrast checks, cloned by js/appearance.js -->
    <template id="ap-check-icons"><@icon name="check_circle" class="ap-check-ok"/><@icon name="warning" class="ap-check-low"/></template>

    <#-- the heading every IPT page has, with a line under it: what it is, then what you can do with it -->
    <div class="container-fluid border-bottom">
        <div class="container">
            <div class="ov-head ov-head-left">
                <div class="ov-grow">
                    <div class="fs-smaller">
                        <nav style="--bs-breadcrumb-divider: url(&#34;data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='8' height='8'%3E%3Cpath d='M2.5 0L1 1.5 3.5 4 1 6.5 2.5 8l4-4-4-4z' fill='currentColor'/%3E%3C/svg%3E&#34;);" aria-label="breadcrumb">
                            <ol class="breadcrumb mb-0">
                                <li class="breadcrumb-item"><a href="${baseURL}/admin/"><@s.text name="breadcrumb.admin"/></a></li>
                                <li class="breadcrumb-item active" aria-current="page"><@s.text name="breadcrumb.admin.ui"/></li>
                            </ol>
                        </nav>
                    </div>
                    <h1 class="pb-2 mb-0 pt-2 ipt-page-title"><@s.text name="admin.home.manageUI"/></h1>
                    <div class="ov-meta"><span><@s.text name="admin.uiManagement.intro"/></span></div>
                </div>
                <div class="ov-acts">
                    <button type="submit" class="btn btn-sm btn-gbif-solid top-button" name="save" value="save"><@icon name="save"/> <@s.text name="button.save"/></button>
                    <a href="${baseURL}/admin/" class="btn btn-sm btn-outline-secondary top-button"><@s.text name="button.back"/></a>
                </div>
            </div>
        </div>
    </div>

    <div class="container-fluid bg-body">
        <div class="container main-content-container">
            <main class="pt-4 pb-5">
                <#if colorSchemeReplaced && previousColorScheme??>
                    <div class="ov-banner ap-banner" role="status">
                        <@icon name="warning" class="ov-ic"/>
                        <div class="ov-grow"><@s.text name="admin.uiManagement.replaced"/></div>
                    </div>
                </#if>

                <section class="ov-card" aria-labelledby="ap-logo-title">
                    <div class="ov-ch"><h2 id="ap-logo-title"><@s.text name="admin.uiManagement.logo"/></h2></div>
                    <div class="ov-sub"><@s.text name="admin.uiManagement.logo.help"/></div>
                    <div class="ap-logo">
                        <div class="ap-logo-preview" id="ap-logo-preview">
                            <span class="ap-logo-default"<#if customLogo> hidden</#if>><@iptLogo.iptLogo id="ap-ipt-logo"/></span>
                            <img id="applogo-image" alt="<@s.text name='admin.uiManagement.iptLogo'/>"<#if customLogo> src="${baseURL}/appLogo.do"<#else> hidden</#if>>
                        </div>
                        <div class="ap-logo-input">
                            <label for="file" class="form-label visually-hidden"><@s.text name="admin.uiManagement.iptLogo"/></label>
                            <input type="file" class="form-control form-control-sm" name="file" id="file" accept="image/png,image/jpeg,image/gif">
                            <@s.fielderror cssClass="invalid-feedback d-block list-unstyled my-1" fieldName="file"/>
                            <div class="invalid-feedback d-block" id="ap-logo-error" hidden></div>
                            <div class="ap-where"><@s.text name="admin.uiManagement.logo.formats"/></div>
                            <button type="button" class="btn btn-sm btn-link ap-logo-remove" id="buttonRemove"<#if !customLogo> hidden</#if>><@icon name="delete"/> <@s.text name="admin.uiManagement.logo.remove"/></button>
                        </div>
                    </div>
                    <div class="ap-logo-link">
                        <label for="logoRedirectUrl" class="ap-label"><@s.text name="admin.uiManagement.logoLink"/></label>
                        <input type="text" class="form-control form-control-sm" id="logoRedirectUrl" name="logoRedirectUrl" value="${logoRedirectUrl!}" placeholder="${baseURL}" inputmode="url" spellcheck="false" autocomplete="off">
                        <@s.fielderror cssClass="invalid-feedback d-block list-unstyled my-1" fieldName="logoRedirectUrl"/>
                        <div class="ap-where"><@s.text name="admin.uiManagement.logoLink.help"/></div>
                    </div>
                </section>

                <section class="ov-card" aria-labelledby="ap-schemes-title">
                    <div class="ov-ch"><h2 id="ap-schemes-title"><@s.text name="admin.uiManagement.schemes"/></h2></div>
                    <div class="ov-sub"><@s.text name="admin.uiManagement.schemes.help"/></div>
                    <div class="ap-schemes">
                        <#list presets as key, scheme>
                            <@schemeButton key=key cs=scheme isDefault=(key?index == 0)/>
                        </#list>
                        <#if previousColorScheme??>
                            <@schemeButton key="previous" cs=previousColorScheme/>
                        </#if>
                    </div>
                </section>

                <section class="ov-card" aria-labelledby="ap-navbar-title">
                    <div class="ov-ch"><h2 id="ap-navbar-title"><@s.text name="admin.uiManagement.group.navbar"/></h2></div>
                    <div class="ov-sub"><@s.text name="admin.uiManagement.contrast.help"/></div>
                    <div class="ov-banner info compact ap-fixed-note">
                        <@icon name="info" class="ov-ic"/>
                        <div class="ov-grow"><@s.text name="admin.uiManagement.navbar.fixed"/></div>
                    </div>
                    <div class="ap-rows">
                        <@colourRow field="navbarLinkColor" value=colorScheme.navbarLinkColor checks="navbar:4.5"/>
                        <@colourRow field="navbarActiveTabColor" value=colorScheme.navbarActiveTabColor checks="navbar:3"/>
                    </div>
                </section>

                <section class="ov-card" aria-labelledby="ap-pages-title">
                    <div class="ov-ch"><h2 id="ap-pages-title"><@s.text name="admin.uiManagement.group.pages"/></h2></div>
                    <div class="ov-sub"><@s.text name="admin.uiManagement.group.pages.help"/></div>
                    <div class="ap-rows">
                        <@colourRow field="primaryColor" value=colorScheme.primaryColor checks="white:4.5"/>
                        <@colourRow field="linkColor" value=colorScheme.linkColor checks="white:4.5"/>
                    </div>
                </section>
            </main>
        </div>
    </div>

    <div class="ap-savebar" id="ap-savebar" aria-hidden="true">
        <div class="container">
            <span class="ap-grow"><@s.text name="admin.uiManagement.savebar.unsaved"/></span>
            <a class="btn btn-sm btn-outline-secondary" href="${baseURL}/admin/appearance.do" id="ap-discard"><@s.text name="admin.uiManagement.savebar.discard"/></a>
            <button type="submit" class="btn btn-sm btn-gbif-solid" name="save" value="save"><@icon name="save"/> <@s.text name="button.save"/></button>
        </div>
    </div>
</form>

<#include "/WEB-INF/pages/inc/footer.ftl">
