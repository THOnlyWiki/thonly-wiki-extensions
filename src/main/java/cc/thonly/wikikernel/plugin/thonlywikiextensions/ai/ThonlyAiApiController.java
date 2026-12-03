package cc.thonly.wikikernel.plugin.thonlywikiextensions.ai;

import cc.thonly.wikikernel.common.access.AccessAction;
import cc.thonly.wikikernel.common.extension.Viewer;
import cc.thonly.wikikernel.common.service.AccessCheck;
import cc.thonly.wikikernel.common.service.CurrentUser;
import cc.thonly.wikikernel.plugin.thonlywikiextensions.ThonlyActivitySchedulePlugin;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * AI 整理接口（全部只允许管理员 / 行政员；默认使用页面的 PROTECT 权限）。
 *
 * <p>注意：这里没有“传入任意 URL / API Key / model 就由服务器代理请求”的接口。
 * 前端只能提交宣传文案、年份和已生成的候选操作；endpoint、model、key 全部来自管理员配置。</p>
 */
@RestController
@RequestMapping("/api/thonly-activity/ai")
public class ThonlyAiApiController {
    @org.springframework.beans.factory.annotation.Autowired
    private ActivityAiSessions sessions;

    @org.springframework.web.bind.annotation.ModelAttribute
    public void privateResponse(jakarta.servlet.http.HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    private static final String PAGE_TITLE = ThonlyActivitySchedulePlugin.PAGE_TITLE;

    private final ThonlyAiConfig config;
    private final ThonlyAiService service;
    private final CurrentUser currentUser;
    private final AccessCheck accessCheck;

    public ThonlyAiApiController(ThonlyAiConfig config, ThonlyAiService service,
                                 CurrentUser currentUser, AccessCheck accessCheck) {
        this.config = config;
        this.service = service;
        this.currentUser = currentUser;
        this.accessCheck = accessCheck;
    }

    @GetMapping("/config")
    public ResponseEntity<Object> config() {
        if (!isAdmin()) {
            return forbidden();
        }
        var value = config.settings();
        return ResponseEntity.ok(Map.of("enabled", value.enabled(), "buttonLabel", value.buttonLabel(),
                "baseUrl", value.baseUrl(), "model", value.model(), "keyConfigured", value.keyConfigured(),
                "allowPrivate", value.allowPrivate(), "images", config.supportsImages()));
    }

    @PostMapping("/config")
    public ResponseEntity<Object> saveConfig(@RequestParam Map<String, String> params) {
        if (!isAdmin()) {
            return forbidden();
        }
        try {
            config.save(checked(params.get("enabled")),
                    params.get("buttonLabel"),
                    params.get("baseUrl"),
                    params.get("model"),
                    params.get("apiKey"),
                    checked(params.get("clearKey")),
                    checked(params.get("allowPrivate")));
            return ResponseEntity.ok(config.settings());
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(Map.of("message", exception.getMessage()));
        }
    }

    @PostMapping("/organize")
    public ResponseEntity<Object> organize(@RequestBody JsonNode body) {
        if (!isAdmin()) {
            return forbidden();
        }
        int year = body == null ? 0 : body.path("year").asInt(0);
        if (year < 2000 || year > 2100) {
            return ResponseEntity.badRequest().body(Map.of("message", "年份不合法。"));
        }
        String text = body == null ? "" : body.path("text").asText("");
        try {
            var session = sessions.create(currentUser.viewer(), year);
            return ResponseEntity.ok(sessions.analyze(currentUser.viewer(), session.path("id").asText(), 0, text, java.util.List.of()));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(Map.of("message", exception.getMessage()));
        } catch (ThonlyAiException exception) {
            return ResponseEntity.status(502).body(Map.of("message", exception.getMessage()));
        }
    }

    @PostMapping("/apply")
    public ResponseEntity<Object> apply(@RequestBody JsonNode body) {
        if (!isAdmin()) {
            return forbidden();
        }
        return ResponseEntity.status(409).body(Map.of("message", "请在审核会话中保存勾选后应用。"));
    }

    @GetMapping("/sessions")
    public ResponseEntity<Object> list(@RequestParam("year") int year) {
        if (!isAdmin()) return forbidden();
        return ResponseEntity.ok(sessions.list(year));
    }

    @PostMapping("/sessions")
    public ResponseEntity<Object> create(@RequestBody JsonNode body) {
        if (!isAdmin()) return forbidden();
        return ResponseEntity.ok(sessions.create(currentUser.viewer(), body.path("year").asInt()));
    }

    @GetMapping("/sessions/{id}")
    public ResponseEntity<Object> session(@org.springframework.web.bind.annotation.PathVariable("id") String id) {
        if (!isAdmin()) return forbidden();
        return ResponseEntity.ok(sessions.get(id));
    }

    @PostMapping("/sessions/{id}/analyze")
    public ResponseEntity<Object> analyze(@org.springframework.web.bind.annotation.PathVariable("id") String id, @RequestBody JsonNode body) {
        if (!isAdmin()) return forbidden();
        java.util.List<cc.thonly.wikikernel.common.ai.AiImage> images = new java.util.ArrayList<>();
        if (body.path("images").size() > 8) throw new IllegalArgumentException("最多上传 8 张图片。");
        for (JsonNode image : body.path("images")) images.add(new cc.thonly.wikikernel.common.ai.AiImage(
                image.path("mediaType").asText(), image.path("data").asText()));
        return ResponseEntity.ok(sessions.analyze(currentUser.viewer(), id, body.path("version").asLong(-1), body.path("text").asText(), images));
    }

    @PostMapping("/sessions/{id}/review")
    public ResponseEntity<Object> review(@org.springframework.web.bind.annotation.PathVariable("id") String id, @RequestBody JsonNode body) {
        if (!isAdmin()) return forbidden();
        return ResponseEntity.ok(sessions.review(currentUser.viewer(), id, body.path("version").asLong(-1), body.path("decisions")));
    }

    @PostMapping("/sessions/{id}/apply")
    public ResponseEntity<Object> applySession(@org.springframework.web.bind.annotation.PathVariable("id") String id, @RequestBody JsonNode body) {
        if (!isAdmin()) return forbidden();
        return ResponseEntity.ok(sessions.apply(currentUser.viewer(), id, body.path("version").asLong(-1)));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(ActivityAiSessions.Conflict.class)
    public ResponseEntity<Object> conflict(ActivityAiSessions.Conflict exception) {
        return ResponseEntity.status(409).body(Map.of("message", exception.getMessage()));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Object> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("message", exception.getMessage()));
    }

    private boolean isAdmin() {
        Viewer viewer = currentUser.viewer();
        return viewer.loggedIn()
                && accessCheck.can(AccessAction.PROTECT, PAGE_TITLE, viewer)
                && accessCheck.blockNotice(viewer).isEmpty();
    }

    private static ResponseEntity<Object> forbidden() {
        return ResponseEntity.status(403).body(Map.of("message", "只有管理员可以使用 AI 整理功能。"));
    }

    private static boolean checked(String value) {
        return "1".equals(value) || "true".equalsIgnoreCase(value) || "on".equalsIgnoreCase(value)
                || "yes".equalsIgnoreCase(value);
    }
}
