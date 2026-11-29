package cl.siga.coreshare.mensajeria.kafka;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class KafkaEventOutboxTest {

    @Test
    void registraElEventoPendienteEnLaTabla() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        KafkaEventOutbox outbox = new KafkaEventOutbox(jdbcTemplate, new ObjectMapper());

        assertThatCode(() -> outbox.registrar(
            "evt-1", "siga.academico.rendimiento", "10", Map.of("idNota", 4)))
            .doesNotThrowAnyException();

        verify(jdbcTemplate).update(anyString(), any(Object[].class));
    }
}
