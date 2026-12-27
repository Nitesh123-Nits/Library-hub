package io.libraryhub.outbox.sample;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.libraryhub.outbox.Inbox;
import io.libraryhub.outbox.OutboxHeaders;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class LedgerListener {

    private final Inbox inbox;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    LedgerListener(Inbox inbox, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.inbox = inbox;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @KafkaListener(topics = LoanService.TOPIC, groupId = "ledger")
    void onLoanEvent(ConsumerRecord<String, String> record) throws JsonProcessingException {
        LoanService.LoanDisbursed event = mapper.readValue(record.value(), LoanService.LoanDisbursed.class);
        inbox.processOnce("ledger", OutboxHeaders.eventId(record), () ->
                jdbc.update("INSERT INTO ledger_entry (loan_id, amount) VALUES (?, ?)", event.loanId(), event.amount()));
    }
}
