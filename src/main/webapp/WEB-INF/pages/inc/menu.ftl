[#ftl output_format="HTML"]
</head>

<script>
    function handleCustomLogoError() {
        document.getElementById("gbif-logo-custom").style = "display: none;";
        document.getElementById("gbif-logo").style = "display: inline-block;";

        var loginPageLogoCustom = document.getElementById("login-page-logo-custom");
        if (loginPageLogoCustom) {
            loginPageLogoCustom.style = "display: none;";
        }

        var loginPageLogo = document.getElementById("login-page-logo");
        if (loginPageLogo) {
            loginPageLogo.style = "display: inline-block;";
        }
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
    <nav class="main-nav navbar navbar-expand-lg navbar-dark ${navbarClass} fixed-top py-0 border-bottom">
        <div class="container-fluid">
            [#-- logo and test badge: one column of the wide-screen grid, plain items of the collapsed bar --]
            <div class="main-nav-start">
            <a href="${logoRedirectURL}" rel="home" class="navbar-brand" aria-label="[@s.text name='menu.home'/]">
                <svg id="gbif-logo"[#if !customLogo] style="display: inline-block;"[/#if] aria-hidden="true" focusable="false" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" x="0px" y="0px" viewBox="0 0 539.7 523.9" xml:space="preserve">
                    <path class="ipt-icon-piece" d="M230.7,255.5c0-102.2,49.9-190.7,198.4-190.7C429.1,167.2,361.7,255.5,230.7,255.5"/>
                    <path class="ipt-icon-piece" d="M468.6,523.9c27.8,0,49.2-4,71.1-12c0-80.9-48.3-138.7-133.5-180.4c-65.2-32.7-145.5-49.7-218.8-49.7C219.5,185.4,196.1,65.7,165,0c-34.5,68.8-56,186.8-22.9,282.8C77,287.6,25.4,315.9,3.6,353.3c-1.6,2.8-5,8.9-3,10c1.6,0.8,4.1-1.7,5.6-3.1c23.5-21.8,54.6-32.4,84.5-32.4c69.1,0,117.8,57.3,152.3,91.7C317.1,493.5,389.4,524.1,468.6,523.9"/>
                </svg>
                [#if customLogo]
                <img id="gbif-logo-custom" src="${baseURL}/appLogo.do" alt="" onerror="handleCustomLogoError()" />
                [/#if]
            </a>
            [#if isTest]
            <span class="mode-badge mode-badge-test">TEST MODE</span>
            [/#if]
            </div>
            <button class="navbar-toggler my-2" type="button" data-bs-toggle="collapse" data-bs-target="#navbarCollapse" aria-controls="navbarCollapse" aria-expanded="false" aria-label="Toggle navigation">
                <svg class="navbar-toggler-icon" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 30"><path stroke="rgba(var(--navbar-link-color), 0.75)" stroke-linecap="round" stroke-miterlimit="10" stroke-width="2" d="M4 7h22M4 15h22M4 23h22"/></svg>
            </button>
            <div class="collapse navbar-collapse ps-2" id="navbarCollapse">
                <!-- Navbar -->
                <ul class="navbar-nav main-nav-links mx-auto mb-md-0">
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

                <div class="main-nav-end d-lg-flex align-content-between">
                    <!-- Health -->
                    <div class="navbar-nav nav-item-border-bottom">
                      [#-- admins only: a dot when a check failed, red if the IPT can't work properly, orange otherwise --]
                      [#assign healthLevel = adminRights?then((action.healthLevel)!"ok", "ok")]
                      <a href="${baseURL}/health.do" class="nav-link position-relative health-link[#if healthLevel != "ok"] health-${healthLevel}[/#if]" title="[@s.text name="portal.health.title"/][#if healthLevel == "bad"]: [@s.text name="portal.health.problems"/][#elseif healthLevel == "warn"]: [@s.text name="portal.health.warnings"/][/#if]">
                          <svg class="gbif-heartbeat-icon [#if currentMenu=='health']active[/#if]" height="20" width="20" xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" x="0px" y="0px" viewBox="-356 246.5 90 77.6"  xml:space="preserve">
                              <path d="M-277.2,286.2h-22.9l-5,11l-10.1-43.8l-10.9,32.8h-18.6c-1.8,0-3.2,1.4-3.2,3.2c0,1.8,1.4,3.2,3.2,3.2h23.3l5.2-15.5l9.2,40l11.1-24.5h18.7c1.8,0,3.2-1.4,3.2-3.2C-274,287.7-275.4,286.2-277.2,286.2z"/>
                          </svg>
                          [#if healthLevel == "bad"]<span class="visually-hidden">[@s.text name="portal.health.problems"/]</span>[#elseif healthLevel == "warn"]<span class="visually-hidden">[@s.text name="portal.health.warnings"/]</span>[/#if]
                      </a>
                    </div>

                    <!-- Languages -->
                    <div id="navbarNavDropdown">
                        [#include "/WEB-INF/pages/inc/languages.ftl"/]
                    </div>

                    <!-- Login, account -->
                    [#if (Session.curr_user)??]
                        <ul class="navbar-nav show-lg-bigger">
                            <li class="nav-item dropdown d-lg-flex align-content-lg-center">
                                <button type="button" class="navbar-button btn btn-sm menu-link m-lg-auto" id="accountDropdownLink" data-bs-toggle="dropdown" aria-expanded="false" title="[@s.text name='menu.account'/]">
                                    <span aria-hidden="true">${Session.curr_user.initials!"A"}</span>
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
                                            <svg class="account-dropdown-icon" focusable="false" aria-hidden="true" viewBox="0 0 24 24" data-testid="AccountCircleIcon">
                                                <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 4c1.93 0 3.5 1.57 3.5 3.5S13.93 13 12 13s-3.5-1.57-3.5-3.5S10.07 6 12 6zm0 14c-2.03 0-4.43-.82-6.14-2.88C7.55 15.8 9.68 15 12 15s4.45.8 6.14 2.12C16.43 19.18 14.03 20 12 20z"></path>
                                            </svg>
                                            [@s.text name="menu.account"/]
                                        </a>
                                    </li>
                                    <li>
                                        <a class="dropdown-item menu-link" href="${baseURL}/logout.do" data-post>
                                            <svg class="account-dropdown-icon" focusable="false" aria-hidden="true" viewBox="0 0 24 24" data-testid="LogoutIcon">
                                                <path d="m17 7-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z"></path>
                                            </svg>
                                            [@s.text name="menu.logout"/]
                                        </a>
                                    </li>
                                </ul>
                            </li>
                        </ul>
                        <div class="show-lg-smaller d-flex gap-3 nav-item-border-top">
                            <a class="nav-link ps-0 show-lg-smaller" href="${baseURL}/logout.do" data-post>
                                [@s.text name="menu.logout"/]
                            </a>
                            <a href="${baseURL}/account.do" class="nav-link show-lg-smaller nav-link-account">
                                ${Session.curr_user.email}
                            </a>
                        </div>
                    [#else]
                        <form action="${baseURL}/login.do" method="post" class="d-lg-flex align-content-lg-center">
                            <button id="login-button" class="btn btn-sm m-lg-auto navbar-button text-capitalize show-lg-bigger" type="submit" name="login-submit">
                                [@s.text name="portal.login"/]
                            </button>
                            <div class="navbar-nav show-lg-smaller nav-item-border-top">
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
