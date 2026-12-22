package kz.maksflower.ai.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class SessionStore {
    record Opened(int turn, Session session) {}

    private record Row(int turn, String state) {}

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    SessionStore(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Новая реплика: номер растёт атомарно, даже если покупатель открыл чат в двух вкладках. */
    Opened open(String conversationId) {
        Row row = jdbc.sql("""
                        INSERT INTO chat_sessions (conversation_id, turn, state) VALUES (:id, 1, :empty::jsonb)
                        ON CONFLICT (conversation_id) DO UPDATE SET turn = chat_sessions.turn + 1, updated_at = now()
                        RETURNING turn, state::text AS state
                        """)
                .param("id", conversationId)
                .param("empty", write(Session.EMPTY))
                .query(Row.class)
                .single();
        return new Opened(row.turn(), read(row.state()));
    }

    void save(String conversationId, Session session) {
        jdbc.sql("UPDATE chat_sessions SET state = :state::jsonb, updated_at = now() WHERE conversation_id = :id")
                .param("state", write(session))
                .param("id", conversationId)
                .update();
    }

    private String write(Session session) {
        try {
            return json.writeValueAsString(session);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Session read(String state) {
        try {
            return json.readValue(state, Session.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
