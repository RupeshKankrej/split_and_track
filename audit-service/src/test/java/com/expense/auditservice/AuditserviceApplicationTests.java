package com.expense.auditservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:audit", "spring.datasource.username=sa", "spring.datasource.password=",
		"spring.kafka.listener.auto-startup=false", "eureka.client.enabled=false" })
class AuditserviceApplicationTests {

	@Test
	void contextLoads() {
	}

}
