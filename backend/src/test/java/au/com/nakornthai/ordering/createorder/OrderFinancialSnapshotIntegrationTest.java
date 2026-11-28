package au.com.nakornthai.ordering.createorder;

import au.com.nakornthai.ordering.infrastructure.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "DB_TEST_URL", matches = ".+")
class OrderFinancialSnapshotIntegrationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("DB_TEST_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("DB_TEST_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("DB_TEST_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired OrderMapper mapper;
    @Autowired PlatformTransactionManager transactions;
    static final UUID ORDER = UUID.fromString("e91eb739-13d8-460f-9b56-9bb5f9d47611");
    static final UUID HOLIDAY = UUID.fromString("e91eb739-13d8-460f-9b56-9bb5f9d47612");
    private void insertZero() {
        jdbc.update("INSERT INTO restaurant_order(id,tracking_hash,request_hash,customer_name,phone,notes,total_minor,created_at,updated_at) VALUES (?, ?, ?, 'test', '0400000000', '', 8550, now(), now())", ORDER, "a".repeat(64), "b".repeat(64));
    }
    private void clean() {
        jdbc.update("DELETE FROM restaurant_order WHERE id = ?", ORDER);
        jdbc.update("DELETE FROM restaurant_holiday_definition WHERE id = ?", HOLIDAY);
    }
    @Test void legacyInsertGetsZeroSnapshotAndBothMappersExposeIt() {
        try {
            insertZero();
            assertEquals(8550L, jdbc.queryForObject("SELECT base_total_minor FROM restaurant_order WHERE id = ?", Long.class, ORDER));
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                var order = em.find(OrderJpaEntity.class, ORDER);
                assertEquals(8550, mapper.map(order, false).financialSnapshot().baseTotalMinor());
                assertEquals(0, mapper.mapStaff(order, false).financialSnapshot().holidaySurchargeMinor());
                assertEquals(0, order.getHolidaySurchargePercentage().compareTo(new BigDecimal("0.00")));
            });
        } finally { clean(); }
    }
    @Test void nonzeroSnapshotSurvivesHolidayModificationDeactivationAndDeletion() {
        try {
            jdbc.update("INSERT INTO restaurant_holiday_definition(id,name,start_date,end_date,recurrence,active,surcharge_percentage) VALUES (?, 'Original holiday', '2028-01-01', '2028-01-01', 'ONE_TIME', true, 15.00)", HOLIDAY);
            jdbc.update("INSERT INTO restaurant_order(id,tracking_hash,request_hash,customer_name,phone,notes,total_minor,base_total_minor,holiday_definition_id,holiday_name,holiday_surcharge_percentage,holiday_surcharge_minor,holiday_applicable_date,created_at,updated_at) VALUES (?, ?, ?, 'test', '0400000000', '', 9833, 8550, ?, 'Original holiday', 15.00, 1283, '2028-01-01', now(), now())", ORDER, "a".repeat(64), "b".repeat(64), HOLIDAY);
            jdbc.update("UPDATE restaurant_holiday_definition SET name='Changed holiday', active=false WHERE id=?", HOLIDAY);
            jdbc.update("DELETE FROM restaurant_holiday_definition WHERE id=?", HOLIDAY);
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                var order = em.find(OrderJpaEntity.class, ORDER);
                var snapshot = mapper.map(order, false).financialSnapshot();
                assertEquals(9833, order.getTotalMinor()); assertEquals(8550, snapshot.baseTotalMinor());
                assertEquals(HOLIDAY, snapshot.holidayDefinitionId()); assertEquals("Original holiday", snapshot.holidayName());
                assertEquals(0, snapshot.holidaySurchargePercentage().compareTo(new BigDecimal("15.00")));
                assertEquals(1283, snapshot.holidaySurchargeMinor());
                assertEquals(LocalDate.of(2028, 1, 1), snapshot.holidayApplicableDate());
                assertEquals(snapshot, mapper.mapStaff(order, false).financialSnapshot());
            });
        } finally { clean(); }
    }
    @Test void rejectsInconsistentAndNegativeSnapshots() {
        try {
            insertZero();
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE restaurant_order SET holiday_surcharge_minor=-1 WHERE id=?", ORDER));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE restaurant_order SET holiday_surcharge_percentage=101 WHERE id=?", ORDER));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE restaurant_order SET base_total_minor=1 WHERE id=?", ORDER));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("UPDATE restaurant_order SET holiday_surcharge_percentage=10 WHERE id=?", ORDER));
        } finally { clean(); }
    }
}
