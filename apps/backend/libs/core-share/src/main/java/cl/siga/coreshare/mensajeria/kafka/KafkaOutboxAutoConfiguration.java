package cl.siga.coreshare.mensajeria.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@AutoConfiguration
@AutoConfigureAfter({JdbcTemplateAutoConfiguration.class, JacksonAutoConfiguration.class})
@EnableScheduling
@ConditionalOnClass(JdbcTemplate.class)
@ConditionalOnBean({JdbcTemplate.class, KafkaEventSender.class})
@ConditionalOnProperty(prefix = "siga.kafka.outbox", name = "enabled", havingValue = "true")
public class KafkaOutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public KafkaEventOutbox kafkaEventOutbox(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new KafkaEventOutbox(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public KafkaOutboxDispatcher kafkaOutboxDispatcher(
            JdbcTemplate jdbcTemplate,
            KafkaEventSender kafkaEventSender) {
        return new KafkaOutboxDispatcher(jdbcTemplate, kafkaEventSender);
    }
}
