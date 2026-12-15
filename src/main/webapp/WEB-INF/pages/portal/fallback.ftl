[#ftl output_format="HTML"]
[#-- Shown by inc/menu.ftl when the styles can't be loaded from the IPT public URL. Nothing here may come from that URL,
     so the page has no header include and carries its own styles, laid out like the shared error pages
     (macros/error_page.ftl): "Error" above the title on the left, the explanation below. --]
[#setting locale="${locale}"]
<!DOCTYPE html>
<html lang="${locale}">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>[@s.text name="error.fallback.title"/]</title>
    <style>
        *, *::before, *::after { box-sizing: border-box; }
        body {
            margin: 0;
            /* System fonts: the IPT's own fonts are served from the public URL too */
            font-family: system-ui, -apple-system, "Segoe UI", "Helvetica Neue", Arial, sans-serif;
            font-size: 1rem;
            line-height: 1.5;
            color: #212529;
            background-color: #fff;
        }
        /* Bootstrap container widths */
        .fb-wrap {
            margin: 0 auto;
            padding: 0 12px;
        }
        @media (min-width: 576px) { .fb-wrap { max-width: 540px; } }
        @media (min-width: 768px) { .fb-wrap { max-width: 720px; } }
        @media (min-width: 992px) { .fb-wrap { max-width: 960px; } }
        @media (min-width: 1200px) { .fb-wrap { max-width: 1140px; } }
        @media (min-width: 1400px) { .fb-wrap { max-width: 1320px; } }
        .fb-band {
            border-bottom: 1px solid #dee2e6;
            padding-top: 24px;
        }
        .fb-head {
            border: 1px solid #dee2e6;
            border-radius: 8px;
            margin-bottom: 24px;
            padding: 32px;
        }
        .fb-code {
            font-size: 0.875rem;
            color: #6c757d;
        }
        .fb-head h1 {
            margin: 0;
            padding: 8px 0;
            font-size: 1.5rem;
            font-weight: 400;
            line-height: 1.2;
            color: #4e565f;
        }
        main.fb-wrap {
            padding-top: 16px;
            padding-bottom: 48px;
        }
        main p {
            margin: 0 0 16px;
        }
        a {
            color: #3d7d25;
            text-decoration: underline;
        }
        a:hover {
            color: #31641e;
        }
        @media (max-width: 575.98px) {
            .fb-head { padding: 16px; }
        }
    </style>
</head>
<body>
<div class="fb-band">
    <div class="fb-wrap">
        <div class="fb-head">
            <div class="fb-code">[@s.text name="basic.error"/]</div>
            <h1>[@s.text name="error.fallback.title"/]</h1>
        </div>
    </div>
</div>
<main class="fb-wrap">
    <p>
        [@s.text name="error.fallback.description"][@s.param]${baseURL}[/@s.param][@s.param]https://ipt.gbif.org/manual/en/ipt/latest/[/@s.param][/@s.text]
    </p>
</main>
</body>
</html>
