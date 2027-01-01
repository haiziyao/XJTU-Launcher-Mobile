//! Read one public article on demand. No account, cookies, WebVPN or remote subresources.
use regex::Regex;
use scraper::{ElementRef, Html, Selector};
use serde_json::{Value, json};
use std::{sync::LazyLock, time::Duration};
use xjtu_login_core::service::{Channel, Error, Result};

const LIMIT: usize = 2 * 1024 * 1024;

fn valid_article(channel: Channel, url: &str) -> bool {
    let host = match channel {
        Channel::Dean | Channel::DeanExam | Channel::DeanCourse | Channel::DeanCompetition => {
            "dean"
        }
        Channel::Graduate => "gs",
        Channel::Student => "xsc",
        Channel::Network => "nic",
    };
    // These sites use /info/<section>/<article>.htm. Validate the raw string
    // before URL normalization so credentials, escapes and dot segments cannot pass.
    static PATH: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^[0-9]{1,12}/[0-9]{1,12}\.html?$").unwrap());
    url.strip_prefix(&format!("https://{host}.xjtu.edu.cn/info/"))
        .is_some_and(|path| PATH.is_match(path))
}

pub(super) async fn article(channel: Channel, url: &str) -> Result<Value> {
    if !valid_article(channel, url) {
        return Err(Error::Input("公告地址"));
    }
    let network = |_: reqwest::Error| Error::Request(xjtu_login_core::Error::Transport);
    let client = reqwest::Client::builder()
        .https_only(true)
        .referer(false)
        .redirect(reqwest::redirect::Policy::none())
        .retry(reqwest::retry::never())
        .connect_timeout(Duration::from_secs(6))
        .timeout(Duration::from_secs(15))
        .build()
        .map_err(network)?;
    let mut response = client.get(url).send().await.map_err(network)?;
    if response.status() != reqwest::StatusCode::OK {
        return Err(Error::Request(xjtu_login_core::Error::Http(
            "公告正文",
            response.status(),
        )));
    }
    let is_html = response
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .and_then(|v| v.split(';').next())
        .is_some_and(|v| v.trim().eq_ignore_ascii_case("text/html"));
    if !is_html || response.content_length().is_some_and(|n| n > LIMIT as u64) {
        return Err(Error::Schema("公告格式"));
    }
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(network)? {
        if chunk.len() > LIMIT - bytes.len() {
            return Err(Error::Schema("公告长度"));
        }
        bytes.extend_from_slice(&chunk);
    }
    parse(std::str::from_utf8(&bytes).map_err(|_| Error::Schema("公告编码"))?)
}

#[derive(Default)]
struct Article {
    text: String,
    extras: bool,
}

impl Article {
    fn newline(&mut self) {
        if !self.text.is_empty() && !self.text.ends_with('\n') {
            self.text.push('\n');
        }
    }

    fn append(&mut self, node: ElementRef<'_>, depth: usize) -> Result<()> {
        let tag = node.value().name();
        if matches!(
            tag,
            "script"
                | "style"
                | "template"
                | "noscript"
                | "form"
                | "button"
                | "input"
                | "select"
                | "textarea"
                | "nav"
        ) || node.attr("hidden").is_some()
            || node.attr("aria-hidden") == Some("true")
            || node.attr("style").is_some_and(|style| {
                let style = style.to_ascii_lowercase().replace(char::is_whitespace, "");
                style.contains("display:none") || style.contains("visibility:hidden")
            })
        {
            return Ok(());
        }
        if depth >= 64 {
            return Err(Error::Schema("公告层级"));
        }
        if matches!(
            tag,
            "iframe" | "img" | "svg" | "video" | "audio" | "object" | "embed" | "canvas"
        ) {
            self.extras = true;
            return Ok(());
        }
        let block = matches!(
            tag,
            "p" | "li"
                | "div"
                | "br"
                | "hr"
                | "section"
                | "tr"
                | "h1"
                | "h2"
                | "h3"
                | "h4"
                | "h5"
                | "h6"
                | "blockquote"
        );
        if block {
            self.newline();
        }
        let mut cells = false;
        for child in node.children() {
            if let Some(text) = child.value().as_text() {
                for c in text.chars() {
                    if c.is_whitespace() {
                        if !self.text.is_empty() && !self.text.ends_with([' ', '\n']) {
                            self.text.push(' ');
                        }
                    } else if !c.is_control() {
                        self.text.push(c);
                    }
                }
            } else if let Some(element) = ElementRef::wrap(child) {
                if matches!(element.value().name(), "td" | "th") {
                    if cells {
                        self.text.push_str("　·　");
                    }
                    cells = true;
                }
                if element.value().name() == "a" && element.attr("href").is_some() {
                    self.extras = true;
                }
                self.append(element, depth + 1)?;
            }
            if self.text.len() > 128 * 1024 {
                return Err(Error::Schema("公告正文"));
            }
        }
        if block {
            self.newline();
        }
        Ok(())
    }
}

fn parse(html: &str) -> Result<Value> {
    let doc = Html::parse_document(html);
    let select = |s: &str| Selector::parse(s).map_err(|_| Error::Schema("公告选择器"));
    // The graduate site may contain Office paragraphs directly under #vsb_content.
    let root = doc
        .select(&select(
            "#vsb_content, [id^='vsb_content_'], .v_news_content",
        )?)
        .next()
        .ok_or(Error::Schema("公告正文"))?;
    let mut article = Article::default();
    article.append(root, 0)?;
    let text = article
        .text
        .lines()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .collect::<Vec<_>>()
        .join("\n");
    article.extras |= doc
        .select(&select(
            "form[name='_newscontent_fromname'] a[href*='DownloadAttachUrl']",
        )?)
        .next()
        .is_some();
    if text.is_empty() && !article.extras {
        return Err(Error::Schema("公告正文"));
    }
    static DATE: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"[0-9]{4}-[0-9]{2}-[0-9]{2}").unwrap());
    let date = doc
        .select(&select(".art-tit p, .con2, .contt_tit span")?)
        .flat_map(|n| n.text())
        .find_map(|s| DATE.find(s).map(|m| m.as_str()))
        .unwrap_or_default();
    Ok(json!({"text":text,"date":date,"extras":article.extras}))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn notice_origin_is_bound_to_the_exact_channel_and_article_path() {
        for (channel, host) in [
            (Channel::Dean, "dean"),
            (Channel::DeanCourse, "dean"),
            (Channel::DeanCompetition, "dean"),
            (Channel::DeanExam, "dean"),
            (Channel::Student, "xsc"),
            (Channel::Network, "nic"),
            (Channel::Graduate, "gs"),
        ] {
            assert!(valid_article(
                channel,
                &format!("https://{host}.xjtu.edu.cn/info/1000/12345.htm")
            ));
        }
        for bad in [
            "http://dean.xjtu.edu.cn/info/1/2.htm",
            "https://gs.xjtu.edu.cn/info/1/2.htm",
            "https://dean.xjtu.edu.cn.example.com/info/1/2.htm",
            "https://dean.xjtu.edu.cn@other.example/info/1/2.htm",
            "https://dean.xjtu.edu.cn/info/1/2.htm?private=1",
            "https://dean.xjtu.edu.cn/info/1/2.htm#part",
            "https://dean.xjtu.edu.cn/info/1/../2.htm",
            "https://dean.xjtu.edu.cn/info/1/%32.htm",
            "https://dean.xjtu.edu.cn/info/1/2.jsp",
            "javascript:alert(1)",
        ] {
            assert!(!valid_article(Channel::Dean, bad));
        }
    }

    #[test]
    fn notice_body_only_includes_visible_plain_text() {
        let value = parse(r#"<header>导航</header><div class="art-tit"><p>发布日期: 2026-01-02</p></div>
            <div id="vsb_content_501"><div class="v_news_content">
            <p>开课<b>通知</b><br>第一周&nbsp;周三</p>
            <script>never()</script><p hidden>隐藏</p><style>.doc{}</style>
            <div style="display: none">隐藏</div><iframe src="https://invalid/">私有</iframe>
            <p><a href="javascript:alert(1)">报名 &amp; 说明</a></p></div></div><footer>页脚</footer>"#).unwrap();
        assert_eq!(
            value,
            json!({"date":"2026-01-02","text":"开课通知\n第一周 周三\n报名 & 说明","extras":true})
        );
    }

    #[test]
    fn notice_graduate_tables_and_supplemental_only_articles() {
        let value = parse(r#"<div id="vsb_content"><style>.docx-wrapper{}</style>
            <table><tr><td>周三</td><td>报告厅</td></tr><tr><td>周五</td><td>阅览室</td></tr></table></div>"#).unwrap();
        assert_eq!(value["text"], "周三　·　报告厅\n周五　·　阅览室");
        assert_eq!(value["extras"], false);
        for html in [
            "<form name='_newscontent_fromname'><div id='vsb_content'></div><a href='/system/?urltype=news.DownloadAttachUrl'>附件</a></form>",
            "<div class='v_news_content'><img src='test.jpg'></div>",
        ] {
            let page = parse(html).unwrap();
            assert_eq!(page["text"], "");
            assert_eq!(page["extras"], true);
        }
        assert!(parse("<body>登录</body>").is_err());
        assert!(parse("<div id='vsb_content'><script>doNotShow()</script></div>").is_err());
    }
}
