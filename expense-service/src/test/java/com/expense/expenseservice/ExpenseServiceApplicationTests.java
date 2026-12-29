package com.expense.expenseservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.expense.expenseservice.client.UserClient;
import com.expense.expenseservice.dto.UserDTO;
import com.expense.expenseservice.repository.ExpenseRepository;
import com.expense.expenseservice.repository.ExpenseSplitRepository;
import com.expense.expenseservice.repository.GroupRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:expense", "spring.datasource.username=sa", "spring.datasource.password=",
		"spring.datasource.driver-class-name=org.h2.Driver",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
		"jwt.secret=" + ExpenseServiceApplicationTests.SECRET, "eureka.client.enabled=false" })
@AutoConfigureMockMvc
class ExpenseServiceApplicationTests {

	static final String SECRET = "test-only-signing-key-0123456789abcdef";
	static final long ASHA = 1, RAVI = 2, OUTSIDER = 3;

	@Autowired
	MockMvc mvc;
	@Autowired
	ObjectMapper json;
	@Autowired
	GroupRepository groups;
	@Autowired
	ExpenseRepository expenses;
	@Autowired
	ExpenseSplitRepository splits;
	@MockitoBean
	UserClient userClient;
	@MockitoBean
	KafkaTemplate<String, String> kafka;

	long groupId;
	long expenseId;

	@BeforeEach
	void ashaAndRaviShareAnExpense() throws Exception {
		splits.deleteAll();
		expenses.deleteAll();
		groups.deleteAll();
		when(userClient.getUser(any())).thenAnswer(i -> user(i.getArgument(0)));
		when(userClient.getUsersByIds(anyList())).thenAnswer(i -> i.<List<Long>>getArgument(0).stream()
				.map(ExpenseServiceApplicationTests::user).toList());
		when(userClient.inviteUser(any())).thenReturn(user(OUTSIDER));

		call(ASHA, "POST", "/api/groups/create", Map.of("name", "Goa \"25\"", "userId", ASHA,
				"memberIds", List.of(ASHA, RAVI))).andExpect(status().isOk());
		groupId = groups.findAll().get(0).getId();
		call(ASHA, "POST", "/api/expenses", expense(groupId, ASHA, RAVI)).andExpect(status().isOk());
		expenseId = expenses.findAll().get(0).getId();
	}

	static UserDTO user(Long id) {
		UserDTO user = new UserDTO();
		user.setId(id);
		user.setName("User \"" + id + "\"");
		return user;
	}

	static Map<String, Object> expense(long groupId, long payer, long debtor) {
		return Map.of("userId", payer, "amount", 100, "description", "Dinner \"at\" Goa",
				"category", "Food", "groupId", groupId,
				"splits", List.of(Map.of("userId", debtor, "amount", 100)));
	}

	static String token(String secret, Long userId, long expiresInMillis) {
		return Jwts.builder().setSubject("someone@test").claim("userId", userId)
				.setExpiration(new Date(System.currentTimeMillis() + expiresInMillis))
				.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
	}

	ResultActions call(long callerId, String method, String path, Object body) throws Exception {
		return send("Bearer " + token(SECRET, callerId, 60_000), method, path, body);
	}

	ResultActions send(String authorization, String method, String path, Object body) throws Exception {
		MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method), path);
		if (authorization != null)
			request.header("Authorization", authorization);
		if (body != null)
			request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
		return mvc.perform(request);
	}

	@Test
	void requestsWithoutAValidTokenAreRejected() throws Exception {
		String[] bad = { null, "Bearer ", "Bearer nonsense",
				"Bearer " + token("some-other-signing-key-0123456789abcdef", ASHA, 60_000),
				"Bearer " + token(SECRET, ASHA, -1000), "Bearer " + token(SECRET, null, 60_000) };
		for (String authorization : bad) {
			send(authorization, "GET", "/api/groups/" + groupId, null).andExpect(status().isUnauthorized());
			send(authorization, "DELETE", "/api/expenses/" + expenseId, null).andExpect(status().isUnauthorized());
		}
		assertThat(expenses.existsById(expenseId)).isTrue();
		send(null, "GET", "/api/expenses/test", null).andExpect(status().isOk());
	}

	@Test
	void membersCanUseTheirGroup() throws Exception {
		call(RAVI, "GET", "/api/groups/user/" + RAVI, null).andExpect(jsonPath("$[0].memberIds.length()").value(2));
		call(RAVI, "GET", "/api/groups/" + groupId, null).andExpect(jsonPath("$.name").value("Goa \"25\""));
		call(RAVI, "GET", "/api/groups/" + groupId + "/balances/" + RAVI, null)
				.andExpect(jsonPath("$[0].amount").value(-100.0));
		call(RAVI, "GET", "/api/expenses/group/" + groupId + "/" + RAVI, null)
				.andExpect(jsonPath("$[0].myShare").value(100.0));
		call(RAVI, "GET", "/api/expenses/user/" + RAVI, null).andExpect(jsonPath("$.length()").value(1));
		call(RAVI, "GET", "/api/expenses/analysis/" + RAVI, null).andExpect(jsonPath("$[0].category").value("Food"));
		call(RAVI, "GET", "/api/expenses/" + expenseId, null).andExpect(jsonPath("$.splits[0].userId").value(RAVI));

		// Settling up: a member records a payment someone else made.
		call(ASHA, "POST", "/api/expenses", expense(groupId, RAVI, ASHA)).andExpect(status().isOk());
		call(ASHA, "GET", "/api/groups/" + groupId + "/balances/" + ASHA, null)
				.andExpect(jsonPath("$.length()").value(0));

		call(RAVI, "PUT", "/api/expenses/" + expenseId, expense(groupId, ASHA, RAVI)).andExpect(status().isOk());
		call(RAVI, "DELETE", "/api/expenses/" + expenseId, null).andExpect(status().isOk());
		assertThat(expenses.existsById(expenseId)).isFalse();
		call(RAVI, "POST", "/api/groups/" + groupId + "/addMembers", Map.of("email", "new@test"))
				.andExpect(jsonPath("$.memberIds.length()").value(3));
	}

	@Test
	void outsidersCannotReadOrChangeAGroup() throws Exception {
		call(OUTSIDER, "GET", "/api/groups/" + groupId, null).andExpect(status().isNotFound());
		call(OUTSIDER, "GET", "/api/groups/" + groupId + "/balances/" + OUTSIDER, null)
				.andExpect(status().isNotFound());
		call(OUTSIDER, "POST", "/api/groups/" + groupId + "/addMembers", Map.of("email", "me@test"))
				.andExpect(status().isNotFound());
		call(OUTSIDER, "GET", "/api/expenses/group/" + groupId + "/" + OUTSIDER, null)
				.andExpect(status().isNotFound());
		call(OUTSIDER, "GET", "/api/expenses/" + expenseId, null).andExpect(status().isNotFound());
		call(OUTSIDER, "POST", "/api/expenses", expense(groupId, ASHA, RAVI)).andExpect(status().isNotFound());
		call(OUTSIDER, "PUT", "/api/expenses/" + expenseId, expense(groupId, ASHA, RAVI))
				.andExpect(status().isNotFound());
		call(OUTSIDER, "DELETE", "/api/expenses/" + expenseId, null).andExpect(status().isNotFound());
		assertThat(expenses.count()).isEqualTo(1);
	}

	@Test
	void nobodyCanActAsSomeoneElse() throws Exception {
		for (String path : List.of("/api/groups/user/" + ASHA, "/api/groups/" + groupId + "/balances/" + ASHA,
				"/api/expenses/user/" + ASHA, "/api/expenses/analysis/" + ASHA,
				"/api/expenses/group/" + groupId + "/" + ASHA))
			call(RAVI, "GET", path, null).andExpect(status().isForbidden());
		call(RAVI, "POST", "/api/groups/create", Map.of("name", "X", "userId", ASHA))
				.andExpect(status().isForbidden());
	}

	@Test
	void expensesCannotInvolvePeopleOutsideTheGroup() throws Exception {
		call(ASHA, "POST", "/api/expenses", expense(groupId, OUTSIDER, ASHA)).andExpect(status().isBadRequest());
		call(ASHA, "POST", "/api/expenses", expense(groupId, ASHA, OUTSIDER)).andExpect(status().isBadRequest());
		call(ASHA, "PUT", "/api/expenses/" + expenseId, expense(groupId, ASHA, OUTSIDER))
				.andExpect(status().isBadRequest());
	}

	@Test
	void expensesWithoutAGroupAreForThePeopleInvolved() throws Exception {
		Map<String, Object> personal = Map.of("userId", ASHA, "amount", 50, "description", "Lunch",
				"splits", List.of(Map.of("userId", RAVI, "amount", 50)));
		call(OUTSIDER, "POST", "/api/expenses", personal).andExpect(status().isForbidden());
		call(ASHA, "POST", "/api/expenses", personal).andExpect(status().isOk());
		long id = expenses.findAll().stream().filter(e -> e.getGroup() == null).findFirst().orElseThrow().getId();

		call(ASHA, "GET", "/api/expenses/" + id, null).andExpect(status().isOk());
		call(RAVI, "GET", "/api/expenses/" + id, null).andExpect(status().isOk());
		call(OUTSIDER, "GET", "/api/expenses/" + id, null).andExpect(status().isNotFound());
	}

	@Test
	void newMembersAreAnnouncedWithValidJson() throws Exception {
		ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
		verify(kafka).send(eq("group-add-topic"), message.capture());
		assertThat(json.readValue(message.getValue(), Map.class)).isEqualTo(Map.of("name", "User \"2\"",
				"groupName", "Goa \"25\"", "addedBy", "User \"1\"", "targetUserId", 2));
	}

	@Test
	void newExpensesAreAnnouncedWithValidJson() throws Exception {
		ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
		verify(kafka).send(eq("expense-added-topic"), message.capture());
		assertThat(json.readValue(message.getValue(), Map.class))
				.isEqualTo(Map.of("targetUserId", 2, "amount", 100.0, "payerName", "User \"1\""));

		// The audit service reads these keys; its own test uses the same message.
		verify(kafka).send(eq("activity-log-topic"), message.capture());
		assertThat(json.readValue(message.getValue(), Map.class)).isEqualTo(Map.of("userId", 1,
				"actionType", "EXPENSE_ADDED", "description", "You added'Dinner \"at\" Goa' for 100"));
	}

}
