package com.expense.auditservice;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.expense.auditservice.consumer.AuditConsumer;
import com.expense.auditservice.repository.ActivityRepository;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:audit", "spring.datasource.username=sa", "spring.datasource.password=",
		"spring.kafka.listener.auto-startup=false", "eureka.client.enabled=false",
		"jwt.secret=" + AuditserviceApplicationTests.SECRET })
@AutoConfigureMockMvc
class AuditserviceApplicationTests {

	static final String SECRET = "test-only-signing-key-0123456789abcdef";
	static final long ASHA = 1, RAVI = 2;

	@Autowired
	MockMvc mvc;
	@Autowired
	AuditConsumer consumer;
	@Autowired
	ActivityRepository activities;

	@BeforeEach
	void ashaAddedAnExpense() {
		activities.deleteAll();
		// The same message ExpenseServiceApplicationTests expects the expense service to send.
		consumer.handleActivityEvent("{\"userId\":1,\"actionType\":\"EXPENSE_ADDED\","
				+ "\"description\":\"You added'Dinner \\\"at\\\" Goa' for 100\"}");
	}

	static String token(String secret, Long userId, long expiresInMillis) {
		return Jwts.builder().setSubject("someone@test").claim("userId", userId)
				.setExpiration(new Date(System.currentTimeMillis() + expiresInMillis))
				.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
	}

	ResultActions activityOf(long userId, String authorization) throws Exception {
		MockHttpServletRequestBuilder request = get("/audit/" + userId);
		if (authorization != null)
			request.header("Authorization", authorization);
		return mvc.perform(request);
	}

	@Test
	void peopleCanReadTheirOwnActivity() throws Exception {
		activityOf(ASHA, "Bearer " + token(SECRET, ASHA, 60_000)).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].actionType").value("EXPENSE_ADDED"))
				.andExpect(jsonPath("$[0].description").value("You added'Dinner \"at\" Goa' for 100"));
	}

	@Test
	void nobodyElseCanReadIt() throws Exception {
		String[] bad = { null, "Bearer nonsense",
				"Bearer " + token("some-other-signing-key-0123456789abcdef", ASHA, 60_000),
				"Bearer " + token(SECRET, ASHA, -1000), "Bearer " + token(SECRET, null, 60_000) };
		for (String authorization : bad)
			activityOf(ASHA, authorization).andExpect(status().isUnauthorized());
		activityOf(ASHA, "Bearer " + token(SECRET, RAVI, 60_000)).andExpect(status().isForbidden());
	}

}
