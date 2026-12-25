package cc.thonly.wikikernel.plugin.thonlywikiextensions.service;

import cc.thonly.wikikernel.common.extension.Viewer;
import cc.thonly.wikikernel.common.service.*;
import cc.thonly.wikikernel.plugin.thonlywikiextensions.service.ActivityStore;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.*;
import tools.jackson.databind.node.*;
import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;

class ActivityEditSkillTest {
    private static final Viewer ADMIN = Viewer.of(1, "审核员", Set.of("管理员"));

    @Test void batchChecksIdentityAndSnapshot() throws Exception {
        try (var f = new Fixture()) {
            f.add("东方A");
            var existing = f.store.list(2026).getFirst();
            var skill = f.skill;
            String input = """
                {"year":2026,"items":[{"name":"东方 Ａ","date":"2026-09-01"},{"name":"东方A","qq":"123"},
                {"name":"东方B","region":"上海","category":"tho"},{"name":"东方B","category":"tho"},
                {"name":"无效","date":"2026/2/30","category":"tho"}]}
                """;
            var drafts = skill.plan(ADMIN, input, List.of()).drafts();
            assertEquals(2, drafts.size());
            assertEquals(1, f.revisions());
            assertTrue(skill.plan(ADMIN, input, drafts).drafts().isEmpty());
            for (var draft : drafts) assertEquals("", skill.apply(ADMIN, draft, ""));
            assertEquals(3, f.revisions());
            assertEquals(2, f.store.list(2026).size());
            assertTrue(skill.plan(ADMIN, input, List.of()).drafts().isEmpty());
            for (var draft : drafts) assertFalse(skill.apply(ADMIN, draft, "").isBlank());
            var changed = f.store.list(2026).stream().filter(r -> r.get("name").equals("东方A")).findFirst().orElseThrow();
            assertEquals("2026/9/1", changed.get("date"));
            assertEquals("123", changed.get("qq"));
            assertEquals(existing.get("status"), changed.get("status"));
            assertTrue(f.store.restore(ADMIN, 1, "回滚"));
            assertEquals(Objects.toString(existing.get("date"), ""), Objects.toString(f.store.list(2026).getFirst().get("date"), ""));
            var next = skill.plan(ADMIN, """
                {"year":2026,"items":[{"name":"东方A","status":"定档"}]}
                """, List.of()).drafts().getFirst();
            var correction = skill.plan(ADMIN, """
                {"year":2026,"revise":true,"items":[{"name":"东方A","status":"延期"}]}
                """, List.of(next)).drafts().getFirst();
            assertTrue(correction.after().contains("延期"));
            f.allowed = false;
            assertFalse(skill.apply(ADMIN, next, "").isBlank());
            f.allowed = true;
            f.store.update(ADMIN, 2026, 1, "tho", "手动", "东方A", "", "", "", "");
            assertFalse(skill.apply(ADMIN, next, "").isBlank());
            assertTrue(skill.plan(ADMIN, """
                {"year":2026,"items":[{"name":"东方A","qq":"1"},{"name":"东方A","qq":"2"}]}
                """, List.of()).drafts().isEmpty());
            f.add("东方A");
            assertTrue(skill.plan(ADMIN, input, List.of()).drafts().isEmpty());
        }
    }

    static final class Fixture implements AutoCloseable {
        final Database db = new Database();
        final ActivityStore store = new ActivityStore();
        boolean allowed = true;
        final ActivityEditSkill skill = new ActivityEditSkill(store, new AccessCheck() {
            public boolean can(cc.thonly.wikikernel.common.access.AccessAction action, String title, Viewer viewer) { return allowed; }
            public Optional<String> blockNotice(Viewer viewer) { return Optional.empty(); }
        }, new ObjectMapper(), db);
        Fixture() throws Exception {
            set(store, "db", db);
            set(store, "logWriter", (LogWriter) (type, actor, target, user, detail) -> db.update("INSERT INTO test_activity_log VALUES (?)", detail));
            db.update("CREATE TABLE test_activity_log (detail TEXT)");
            db.update("CREATE TABLE thonly_activity_revision (id INTEGER PRIMARY KEY, \"year\" INTEGER, activity_id INTEGER, action TEXT,"
                    + "category TEXT, status TEXT, name TEXT, region TEXT, date TEXT, qq TEXT, revision_user TEXT, comment TEXT, created_at TEXT)");
        }
        long add(String name) { return store.add(ADMIN, 2026, "tho", "计划", name, "", "", "", "fixture"); }
        long revisions() { return db.query("SELECT id FROM thonly_activity_revision").size(); }
        public void close() throws Exception { db.close(); }
    }
    private static void set(Object target, String fieldName, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(fieldName); field.setAccessible(true); field.set(target, value);
    }
    static final class Database implements PluginDatabase, AutoCloseable {
        final Connection connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID());
        Database() throws SQLException { }
        public String databaseProductName() { return "H2"; }
        public List<String> tableNames() { return List.of("thonly_activity_2026"); }
        PreparedStatement statement(String sql, Object... args) throws SQLException {
            var statement = connection.prepareStatement(sql); for (int i=0;i<args.length;i++) statement.setObject(i+1,args[i]); return statement;
        }
        public int update(String sql, Object... args) { try (var s=statement(sql,args)) { return s.executeUpdate(); } catch(SQLException e) { throw new IllegalStateException(e); } }
        public List<DbRow> query(String sql, Object... args) {
            try (var s=statement(sql,args); var rows=s.executeQuery()) {
                List<DbRow> result = new ArrayList<>(); var meta=rows.getMetaData();
                while(rows.next()) { Map<String,Object> map=new LinkedHashMap<>(); for(int i=1;i<=meta.getColumnCount();i++) map.put(meta.getColumnLabel(i),rows.getObject(i)); result.add(new DbRow(map)); }
                return result;
            } catch(SQLException e) { throw new IllegalStateException(e); }
        }
        public Optional<DbRow> queryOne(String sql,Object... args) { return query(sql,args).stream().findFirst(); }
        public long insert(String sql,Object... args) { throw new UnsupportedOperationException(); }
        public <T> T transaction(Supplier<T> work) {
            try {
                if (!connection.getAutoCommit()) return work.get();
                connection.setAutoCommit(false);
                try { T result=work.get(); connection.commit(); return result; }
                catch(RuntimeException e) { connection.rollback(); throw e; }
                finally { connection.setAutoCommit(true); }
            } catch(SQLException e) { throw new IllegalStateException(e); }
        }
        public void close() throws SQLException { connection.close(); }
    }
}
