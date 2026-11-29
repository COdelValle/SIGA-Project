package cl.siga.coreshare.mensajeria.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class KafkaOutboxDispatcherTest {

    private JdbcTemplate jdbcTemplate;
    private KafkaEventSender sender;
    private KafkaOutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        sender = mock(KafkaEventSender.class);
        dispatcher = new KafkaOutboxDispatcher(jdbcTemplate, sender);
    }

    @Test
    void sinPendientesNoEnviaNiActualiza() {
        prepararFilas(new String[0][]);

        dispatcher.publicarPendientes();

        verify(sender, never()).enviar(anyString(), anyString(), anyString());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void enviaEventoYLoMarcaComoEnviado() {
        prepararFilas(new String[][] {fila("evt-1", "siga.academico.rendimiento", "10", "{}", 0)});

        dispatcher.publicarPendientes();

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(sender).enviar(eq("siga.academico.rendimiento"), eq("10"), payload.capture());
        assertThat(payload.getValue()).isEqualTo("{}");
        verify(jdbcTemplate).update(argThat(sql -> sql.contains("ENVIADO")), eq("evt-1"));
    }

    @Test
    void fallaDelSenderMantienePendienteConBackoff() {
        prepararFilas(new String[][] {fila("evt-2", "siga.academico.asistencias", "10", "{}", 1)});
        doThrow(new IllegalStateException("broker caido"))
            .when(sender).enviar(anyString(), anyString(), anyString());

        dispatcher.publicarPendientes();

        verify(jdbcTemplate).update(argThat(sql -> sql.contains("SET estado = ?")),
            eq("PENDIENTE"), eq(2), any(), argThat(detalle -> detalle.toString().contains("broker caido")),
            eq("evt-2"));
    }

    private void prepararFilas(String[][] filas) {
        when(jdbcTemplate.query(anyString(), any(RowMapper.class))).thenAnswer(invocacion -> {
            RowMapper<?> mapper = invocacion.getArgument(1);
            List<Object> resultado = new ArrayList<>();
            for (int i = 0; i < filas.length; i++) {
                resultado.add(mapper.mapRow(resultSet(filas[i]), i));
            }
            return resultado;
        });
    }

    private ResultSet resultSet(String[] fila) throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id_evento")).thenReturn(fila[0]);
        when(rs.getString("topic")).thenReturn(fila[1]);
        when(rs.getString("clave")).thenReturn(fila[2]);
        when(rs.getString("payload")).thenReturn(fila[3]);
        when(rs.getInt("intentos")).thenReturn(Integer.parseInt(fila[4]));
        return rs;
    }

    private String[] fila(String idEvento, String topic, String clave, String payload, int intentos) {
        return new String[] {idEvento, topic, clave, payload, String.valueOf(intentos)};
    }
}
