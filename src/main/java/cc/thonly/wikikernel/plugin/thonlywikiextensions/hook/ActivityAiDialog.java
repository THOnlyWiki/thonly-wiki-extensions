package cc.thonly.wikikernel.plugin.thonlywikiextensions.hook;

import org.springframework.context.i18n.LocaleContextHolder;
import java.util.Map;

final class ActivityAiDialog {
    private static final ActivityLogType MESSAGES = new ActivityLogType();
    static String render() {
        var locale = LocaleContextHolder.getLocale();
        Map<String, String> bundle = MESSAGES.messages().getOrDefault(locale.toLanguageTag(),
                MESSAGES.messages().getOrDefault(locale.getLanguage(), MESSAGES.messages().get("zh")));
        StringBuilder html = new StringBuilder("<div class=\"wiki-dialog-overlay\" id=\"thonly-ai-dialog\" hidden>")
                .append("<div class=\"wiki-dialog thonly-ai-dialog\" role=\"dialog\" aria-modal=\"true\" aria-labelledby=\"thonly-ai-title\">")
                .append("<div class=\"wiki-dialog-title\"><span id=\"thonly-ai-title\">").append(t(bundle, "title"))
                .append("</span><button type=\"button\" class=\"wiki-dialog-close\" aria-label=\"").append(t(bundle, "close")).append("\">×</button></div>")
                .append("<div class=\"wiki-dialog-body\"><p>").append(t(bundle, "intro")).append("</p>")
                .append("<div class=\"thonly-ai-session-bar\"><label>").append(t(bundle, "sessions"))
                .append("<select id=\"thonly-ai-sessions\"></select></label>")
                .append(button(bundle, "new", "newSession")).append(button(bundle, "reload", "reload")).append("</div>")
                .append("<p id=\"thonly-ai-meta\" class=\"wiki-hint\"></p><p id=\"thonly-ai-status\" role=\"status\" aria-live=\"polite\"></p>")
                .append("<details id=\"thonly-ai-history\"><summary>").append(t(bundle, "history")).append("</summary><div id=\"thonly-ai-turns\"></div></details>")
                .append("<label for=\"thonly-ai-text\">").append(t(bundle, "input")).append("</label>")
                .append("<textarea id=\"thonly-ai-text\" class=\"thonly-ai-text\" rows=\"4\" maxlength=\"120000\"></textarea>")
                .append("<label id=\"thonly-ai-upload-label\" hidden>").append(t(bundle, "images"))
                .append("<input type=\"file\" id=\"thonly-ai-images\" accept=\"image/png,image/jpeg\" multiple></label>")
                .append("<p class=\"wiki-hint\" id=\"thonly-ai-image-hint\"></p><div id=\"thonly-ai-attachments\"></div>")
                .append("<div class=\"thonly-ai-actions\">").append(button(bundle, "organize", "analyze")).append("</div>")
                .append("<p class=\"thonly-ai-heading\" role=\"heading\" aria-level=\"3\">").append(t(bundle, "proposals")).append("</p><div id=\"thonly-ai-result\"></div>")
                .append("<details><summary>").append(t(bundle, "audit")).append("</summary><div id=\"thonly-ai-audit\"></div></details></div>")
                .append("<div class=\"wiki-dialog-actions thonly-ai-actions\">").append(button(bundle, "save-review", "saveReview"))
                .append(button(bundle, "apply", "apply")).append("<button type=\"button\" class=\"wiki-button thonly-ai-cancel\">")
                .append(t(bundle, "close")).append("</button></div>");
        bundle.forEach((key, value) -> {
            if (key.startsWith("activity.ai.")) html.append("<span hidden data-ai-label=\"")
                    .append(esc(key.substring("activity.ai.".length()))).append("\">").append(esc(value)).append("</span>");
        });
        return html.append("</div></div>").toString();
    }
    private static String button(Map<String, String> bundle, String id, String label) {
        return "<button type=\"button\" class=\"wiki-button\" id=\"thonly-ai-" + id + "\">" + t(bundle, label) + "</button>";
    }
    private static String t(Map<String, String> bundle, String key) { return esc(bundle.getOrDefault("activity.ai." + key, key)); }
    private static String esc(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
}
