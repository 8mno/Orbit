use crate::clipboard::{write_text, MAX_CLIPBOARD_BYTES};
use crate::notification::notify_local;
use crate::state::State;

/// A single http(s) address with no spaces.
pub fn is_link(text: &str) -> bool {
    let text = text.trim();
    (text.starts_with("http://") || text.starts_with("https://"))
        && !text.chars().any(char::is_whitespace)
}

/// Text or a link sent from a paired phone: copy it, tell the user, and log it.
/// Links are never opened automatically; the user decides what to do with them.
pub async fn receive(state: &State, text: &str) -> Result<(), String> {
    if text.is_empty() {
        return Err("nothing to share".into());
    }
    if text.len() > MAX_CLIPBOARD_BYTES {
        return Err("text exceeds the 128 KiB limit".into());
    }
    let link = is_link(text);
    let copied = write_text(text).await;
    if copied.is_ok() {
        state.record_clipboard("received", text);
    }
    let preview: String = text.chars().take(140).collect();
    let (title, note) = if link {
        ("Link from your phone", "Copied to your clipboard")
    } else {
        ("Text from your phone", "Copied to your clipboard")
    };
    let body = if copied.is_ok() {
        format!("{preview}\n{note}")
    } else {
        preview
    };
    if state.features.popup_allowed("popupText") {
        notify_local(title.to_string(), body).await;
    }
    state.log_activity(
        "received",
        if link {
            "Received a link".to_string()
        } else {
            "Received text".to_string()
        },
    );
    copied
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn recognises_links() {
        assert!(is_link("https://example.com/a?b=1"));
        assert!(is_link("  http://localhost:8080 "));
        assert!(!is_link("see https://example.com"));
        assert!(!is_link("ftp://example.com"));
        assert!(!is_link("hello"));
    }
}
