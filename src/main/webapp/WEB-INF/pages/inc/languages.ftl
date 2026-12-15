[#ftl]
[#include "/WEB-INF/pages/macros/icon.ftl"]
[#assign interfaceLanguges = {
"en": "English",
"fr": "Français",
"es": "Español",
"zh": "繁體中文",
"pt": "Português",
"ja": "日本語",
"ru": "Русский"
}]

<ul class="navbar-nav">
    [#if !requestURL?has_content]
        [#assign requrl = baseURL + "?request_locale="]
    [#elseif requestURL?contains("?")]
        [#assign requrl = requestURL + "&request_locale="]
    [#else]
        [#assign requrl = requestURL + "?request_locale="]
    [/#if]
    <!-- add more languages as translations become available. -->

    <li class="nav-item dropdown">
        <a class="nav-link" href="#" id="languageDropdownLink" role="button" data-bs-toggle="dropdown" aria-expanded="false" title="[@s.text name='portal.language.title'/]">
            <svg class="nav-globe" viewBox="0 0 24 24" aria-hidden="true" focusable="false"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.5 2.6 3.8 5.6 3.8 9s-1.3 6.4-3.8 9c-2.5-2.6-3.8-5.6-3.8-9S9.5 5.6 12 3z"/></svg>
            <span class="nav-lang-code d-none d-lg-inline" aria-hidden="true">${localeLanguage?upper_case}</span>
            [@icon name="expand_more" class="nav-chevron d-none d-lg-inline-block"/]
            [#-- in the collapsed (phone) menu the icon gets its name next to it --]
            <span class="d-lg-none ms-2">[@s.text name='portal.language.title'/]</span>
        </a>
        <ul class="dropdown-menu dropdown-menu-end dropdown-menu-light text-light fs-smaller" aria-labelledby="languageDropdownLink">
            [#list interfaceLanguges as lang, name]
                [#if lang != localeLanguage]
                    <li>
                        <a class="dropdown-item menu-link" href="${requrl}${lang}">
                            [@icon name="check" class="invisible"/]
                            ${name}
                        </a>
                    </li>
                [#else]
                    <li>
                        <a class="dropdown-item dropdown-item-active menu-link" >
                            [@icon name="check" class="text-gbif-primary"/]
                            ${name}
                        </a>
                    </li>
                [/#if]
            [/#list]
        </ul>
    </li>
</ul>
