from hypermind_worker.extract import extract_web, protect_code_blocks, restore_code_blocks

PROSE = " ".join(["Next.js is a React framework for building full-stack web applications."] * 25)

# nextjs.org: the code sits in a tab widget (no prose inside) that trafilatura drops as boilerplate.
NEXT_LIKE = f"""<html><head><title>Installation</title></head><body><main><article>
<h1>Installation</h1><p>{PROSE}</p>
<h2>Quick start</h2><p>Create a new Next.js app named my-app, then start the dev server.</p>
<div class="not-prose"><div data-state="active"><div data-focusable-code-region="">
<div data-geist-code-block=""><div class="border-x"><button>pnpm</button><button>npm</button>
<pre><code><span class="line">pnpm create next-app@latest my-app --yes</span><span class="line">cd my-app</span><span class="line">pnpm dev</span></code></pre>
</div></div></div></div></div>
<p>The default setup enables TypeScript, Tailwind CSS and the App Router.</p>
</article></main></body></html>"""

# tailwindcss.com: the code block survives trafilatura, but its lines are separate elements without newlines.
TAILWIND_LIKE = f"""<html><head><title>Install Tailwind CSS with Next.js</title></head><body><article>
<h1>Install Tailwind CSS with Next.js</h1><p>{PROSE}</p>
<p>Create a postcss.config.mjs file in the root of your project.</p>
<pre><code><div class="line">const config = {{</div><div class="line">  plugins: {{ "@tailwindcss/postcss": {{}} }},</div><div class="line">}};</div></code></pre>
<p>Then import Tailwind in your CSS.</p></article></body></html>"""


def test_code_in_a_widget_is_kept_with_its_lines():
    ex = extract_web(NEXT_LIKE, "https://nextjs.org/docs/app/getting-started/installation", "docs")
    text = "\n".join(p.content for p in ex.parts)
    assert "```\npnpm create next-app@latest my-app --yes\ncd my-app\npnpm dev\n```" in text
    assert "The default setup enables" in text  # prose after the widget is kept too
    assert "HMCODEBLOCK" not in text


def test_line_per_element_code_gets_newlines():
    ex = extract_web(TAILWIND_LIKE, "https://tailwindcss.com/docs/installation/framework-guides/nextjs", "docs")
    text = "\n".join(p.content for p in ex.parts)
    assert 'const config = {\n  plugins: { "@tailwindcss/postcss": {} },\n};' in text


def test_articles_get_code_without_fences():
    ex = extract_web(TAILWIND_LIKE, "https://example.com/post", "article")
    text = "\n".join(p.content for p in ex.parts)
    assert "const config = {" in text and "```" not in text and "HMCODEBLOCK" not in text


def test_pages_without_code_are_unchanged():
    html = f"<html><body><article><p>{PROSE}</p></article></body></html>"
    assert protect_code_blocks(html) == (html, [])
    assert restore_code_blocks("plain text", [], fenced=True) == "plain text"


def test_unparseable_html_is_left_alone():
    assert protect_code_blocks("") == ("", [])
