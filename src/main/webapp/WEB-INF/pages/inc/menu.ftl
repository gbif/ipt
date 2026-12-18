[#ftl output_format="HTML"]
[#include "/WEB-INF/pages/macros/icon.ftl"]
[#import "/WEB-INF/pages/macros/ipt_logo.ftl" as logo]
</head>

<script>
    function handleCustomLogoError() {
        document.getElementById("gbif-logo-custom").style = "display: none;";
        document.getElementById("gbif-logo").style = "display: inline-block;";
    }
</script>
<script>
    // Check that the public URL works, otherwise show the fallback page. Pages opened through the public URL load
    // its styles already, so only pages opened another way (an IP address, a proxy) ask for them again.
    document.addEventListener("DOMContentLoaded", function() {
        var baseUrl = "${baseURL?js_string?no_esc}";
        var fallbackUrl = "${(request.contextPath)!""}/fallback.do";
        if (window.location.href.indexOf(baseUrl + "/") === 0 || window.location.href === baseUrl) {
            return;
        }
        var xhr = new XMLHttpRequest();
        xhr.open("HEAD", baseUrl + "/styles/main.css");
        xhr.onload = function() {
            if (xhr.status !== 200) {
                window.location.href = fallbackUrl;
            }
        };
        xhr.onerror = function() {
            window.location.href = fallbackUrl;
        };
        xhr.send();
    });
</script>

<body class="bg-body d-flex flex-column h-100">

[#assign currentLocale = .vars["locale"]!"en"/]
[#-- without an action to ask, request the custom logo and fall back to the IPT logo when there is none --]
[#assign customLogo = (action.customLogo)!true/]
[#assign resourceTypeLowerCase = (resource.coreType?lower_case)!"other"]
[#assign resourceSubtypeLowerCase = (resource.subtype?lower_case)!""]
[#if !cfg.devMode() && cfg.getRegistryType()?has_content && cfg.getRegistryType()=='PRODUCTION']
    [#assign navbarClass = "bg-gbif-main-navbar"/]
    [#assign isTest = false/]
[#else]
    [#assign navbarClass = "bg-gbif-main-navbar-test"/]
    [#assign isTest = true/]
[/#if]

<header>
    <nav class="main-nav navbar navbar-expand-xl navbar-dark ${navbarClass} fixed-top py-0 border-bottom">
        [#-- as wide as the page body below it --]
        <div class="container">
            [#-- logo and test badge: one column of the wide-screen grid, plain items of the collapsed bar --]
            <div class="main-nav-start">
            <a href="${logoRedirectURL!baseURL}" rel="home" class="navbar-brand" aria-label="[@s.text name='menu.home'/]">
                [@logo.iptLogo id="gbif-logo" style=customLogo?then("", "display: inline-block;")/]
                [#if customLogo]
                <img id="gbif-logo-custom" src="${baseURL}/appLogo.do" alt="" onerror="handleCustomLogoError()" />
                [/#if]
            </a>
            [#if isTest]
            <span class="mode-badge mode-badge-test">[@s.text name="menu.testMode"/]</span>
            [/#if]
            </div>
            <button class="navbar-toggler my-2" type="button" data-bs-toggle="collapse" data-bs-target="#navbarCollapse" aria-controls="navbarCollapse" aria-expanded="false" aria-label="Toggle navigation">
                <svg class="navbar-toggler-icon" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 30"><path stroke="rgba(var(--navbar-link-color), 0.75)" stroke-linecap="round" stroke-miterlimit="10" stroke-width="2" d="M4 7h22M4 15h22M4 23h22"/></svg>
            </button>
            <div class="collapse navbar-collapse ps-2" id="navbarCollapse">
                <!-- Navbar -->
                <ul class="navbar-nav main-nav-links mb-md-0">
                    [#-- only next to Manage: a lone Home looks odd, the logo leads home (with a custom logo link, the login page links it) --]
                    [#if managerRights]
                    <li class="nav-item nav-item-border-bottom">
                        <a class="nav-link custom-nav-link [#if currentMenu=='home']active[/#if]" href="${baseURL}/">[@s.text name="menu.home"/]</a>
                    </li>
                    [/#if]
                    [#if managerRights]
                        <li class="nav-item nav-item-border-bottom">
                            <a class="nav-link custom-nav-link [#if currentMenu=='manage']active[/#if]" href="${baseURL}/manage/">[@s.text name="menu.manage"/]</a>
                        </li>
                    [/#if]
                    [#if adminRights]
                        <li class="nav-item nav-item-border-bottom">
                            <a class="nav-link custom-nav-link [#if currentMenu=='admin']active[/#if]" href="${baseURL}/admin/">[@s.text name="menu.admin"/]</a>
                        </li>
                    [/#if]
                </ul>

                <div class="main-nav-end d-xl-flex align-content-between">
                    <!-- Health -->
                    <div class="navbar-nav nav-item-border-bottom">
                      [#-- admins only: a dot when a check failed, red if the IPT can't work properly, orange otherwise --]
                      [#assign healthLevel = adminRights?then((action.healthLevel)!"ok", "ok")]
                      <a href="${baseURL}/health.do" class="nav-link position-relative health-link[#if healthLevel != "ok"] health-${healthLevel}[/#if]" title="[@s.text name="portal.health.title"/][#if healthLevel == "bad"]: [@s.text name="portal.health.problems"/][#elseif healthLevel == "warn"]: [@s.text name="portal.health.warnings"/][/#if]">
                          <svg class="gbif-heartbeat-icon [#if currentMenu=='health']active[/#if]" height="20" width="20" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" x="0px" y="0px" viewBox="-356 246.5 90 77.6"  xml:space="preserve">
                              <path d="M-277.2,286.2h-22.9l-5,11l-10.1-43.8l-10.9,32.8h-18.6c-1.8,0-3.2,1.4-3.2,3.2c0,1.8,1.4,3.2,3.2,3.2h23.3l5.2-15.5l9.2,40l11.1-24.5h18.7c1.8,0,3.2-1.4,3.2-3.2C-274,287.7-275.4,286.2-277.2,286.2z"/>
                          </svg>
                          [#-- in the collapsed (phone) menu the icon gets its name next to it --]
                          <span class="d-xl-none ms-2">[@s.text name="portal.health.title"/]</span>
                          [#if healthLevel == "bad"]<span class="visually-hidden">[@s.text name="portal.health.problems"/]</span>[#elseif healthLevel == "warn"]<span class="visually-hidden">[@s.text name="portal.health.warnings"/]</span>[/#if]
                      </a>
                    </div>

                    <!-- Languages -->
                    <div id="navbarNavDropdown">
                        [#include "/WEB-INF/pages/inc/languages.ftl"/]
                    </div>

                    <!-- Login, account -->
                    [#if (Session.curr_user)??]
                        <ul class="navbar-nav show-nav-wide">
                            <li class="nav-item dropdown d-xl-flex align-content-xl-center">
                                <button type="button" class="navbar-account menu-link m-xl-auto" id="accountDropdownLink" data-bs-toggle="dropdown" aria-expanded="false" title="[@s.text name='menu.account'/]">
                                    <span class="nav-avatar" aria-hidden="true">${Session.curr_user.initials!"A"}</span>
                                    [@icon name="expand_more" class="nav-chevron"/]
                                    <span class="visually-hidden">[@s.text name='menu.account'/]</span>
                                </button>
                                <ul class="dropdown-menu dropdown-menu-end dropdown-menu-light text-light fs-smaller" aria-labelledby="accountDropdownLink">
                                    <li>
                                        <a class="dropdown-item menu-link" href="${baseURL}/account.do">
                                            ${Session.curr_user.name}<br>
                                            <small id="account-dropdown-email">${Session.curr_user.email}</small><br>
                                        </a>
                                    </li>
                                    <li><hr class="dropdown-divider"></li>
                                    <li>
                                        <a class="dropdown-item menu-link" href="${baseURL}/account.do">
                                            [@icon name="account_circle" class="account-dropdown-icon"/]
                                            [@s.text name="menu.account"/]
                                        </a>
                                    </li>
                                    <li>
                                        <a class="dropdown-item menu-link" href="${baseURL}/logout.do" data-post>
                                            [@icon name="logout" class="account-dropdown-icon"/]
                                            [@s.text name="menu.logout"/]
                                        </a>
                                    </li>
                                </ul>
                            </li>
                        </ul>
                        [#-- collapsed (phone) menu: account and log out as entries with icon and name, like health and language --]
                        <div class="show-nav-collapsed nav-item-border-top">
                            <a href="${baseURL}/account.do" class="nav-link nav-link-account d-flex align-items-center py-2">
                                [@icon name="account_circle" class="nav-menu-icon"/]
                                <span class="ms-2">[@s.text name="menu.account"/]<small class="d-block text-muted">${Session.curr_user.email}</small></span>
                            </a>
                            <a class="nav-link d-flex align-items-center py-2" href="${baseURL}/logout.do" data-post>
                                [@icon name="logout" class="nav-menu-icon"/]
                                <span class="ms-2">[@s.text name="menu.logout"/]</span>
                            </a>
                        </div>
                    [#elseif currentMenu != "login"]
                        <form action="${baseURL}/login.do" method="post" class="d-xl-flex align-content-xl-center">
                            <button id="login-button" class="btn m-xl-auto navbar-login text-capitalize show-nav-wide" type="submit" name="login-submit">
                                [@s.text name="portal.login"/]
                            </button>
                            <div class="navbar-nav show-nav-collapsed nav-item-border-top">
                                <a href="javascript:{}" class="nav-link text-capitalize" onclick="this.closest('form').submit();return false;">
                                    [@s.text name="portal.login"/]
                                </a>
                            </div>
                        </form>
                    [/#if]
                </div>
            </div>
        </div>
    </nav>

</header>

[#-- texts for the dialogs IPT.confirm() builds (js/dialog.js) --]
<div id="dialog-confirm" hidden
     data-icons="${baseURL}/images/icons/material-icons.svg"
     data-confirm="[@s.text name='button.confirm'/]"
     data-cancel="[@s.text name='button.cancel'/]"
     data-type="[@s.text name='dialog.type'/]"
     data-hint-agree="[@s.text name='dialog.hint.agree'/]"
     data-hint-type="[@s.text name='dialog.hint.type'/]"
     data-hint-select="[@s.text name='dialog.hint.select'/]"></div>
