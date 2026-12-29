package com.expense.identityservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.expense.identityservice.entity.User;
import com.expense.identityservice.entity.UserStatus;
import com.expense.identityservice.repository.UserRepository;
import com.expense.identityservice.security.JwtUtil;
import com.expense.identityservice.service.UserService;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.jsonwebtoken.security.WeakKeyException;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:identity", "spring.datasource.username=sa", "spring.datasource.password=",
		"spring.mail.username=test", "spring.mail.password=test",
		"jwt.secret=test-only-signing-key-0123456789abcdef", "eureka.client.enabled=false" })
@AutoConfigureMockMvc
class IdentityServiceApplicationTests {

	@Autowired
	MockMvc mvc;
	@Autowired
	UserRepository users;
	@Autowired
	UserService userService;
	@Autowired
	JwtUtil jwtUtil;
	@Autowired
	ObjectMapper json;
	@MockitoBean
	KafkaTemplate<String, String> kafka;

	@BeforeEach
	void clear() {
		users.deleteAll();
	}

	ResultActions call(String path, Map<String, ?> body) throws Exception {
		return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
	}

	@Test
	void registeringCannotOverwriteAnotherAccount() throws Exception {
		call("/api/auth/register", Map.of("name", "Asha", "email", "asha@test", "password", "right"));
		Long ashaId = users.findByEmail("asha@test").getId();

		call("/api/auth/register", Map.of("id", ashaId, "status", "INVITED",
				"name", "Mallory", "email", "mallory@test", "password", "other")).andExpect(status().isOk());

		assertThat(users.findById(ashaId).orElseThrow().getEmail()).isEqualTo("asha@test");
		assertThat(users.findByEmail("mallory@test").getStatus()).isEqualTo(UserStatus.ACTIVE);
	}

	@Test
	void sameEmailCannotRegisterTwice() throws Exception {
		Map<String, String> asha = Map.of("name", "Asha", "email", "asha@test", "password", "right");
		call("/api/auth/register", asha).andExpect(status().isOk());
		call("/api/auth/register", asha).andExpect(status().isBadRequest())
				.andExpect(content().string("Email already exists"));

		call("/api/auth/login", asha).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Asha"));
	}

	@Test
	void accountsFromBeforeStatusWasSetCannotBeTakenOver() throws Exception {
		User old = new User();
		old.setEmail("old@test");
		users.save(old);

		call("/api/auth/register", Map.of("name", "X", "email", "old@test", "password", "x"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void databaseRejectsDuplicateEmails() {
		User first = new User();
		first.setEmail("same@test");
		users.save(first);
		User second = new User();
		second.setEmail("same@test");
		assertThatThrownBy(() -> users.save(second)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void blankFieldsAreRejected() throws Exception {
		call("/api/auth/register", Map.of("name", "X", "email", "", "password", "x"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void invitedPersonIsAnnouncedAndCanClaimTheAccount() throws Exception {
		userService.inviteUser("ravi@test", "Ravi \"RK\"");

		ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
		verify(kafka).send(eq("user-invite-topic"), message.capture());
		assertThat(json.readValue(message.getValue(), Map.class))
				.isEqualTo(Map.of("email", "ravi@test", "name", "Ravi \"RK\""));

		call("/api/auth/register", Map.of("name", "Ravi", "email", "ravi@test", "password", "x"))
				.andExpect(status().isOk());
		assertThat(users.findByEmail("ravi@test").getStatus()).isEqualTo(UserStatus.ACTIVE);
	}

	@Test
	void tokensDependOnTheConfiguredKey() {
		String forged = new JwtUtil("some-other-signing-key-0123456789abcdef").generateToken(1L, "asha@test");
		assertThat(jwtUtil.validateToken(forged)).isFalse();
		assertThat(jwtUtil.validateToken(jwtUtil.generateToken(1L, "asha@test"))).isTrue();
		assertThatThrownBy(() -> new JwtUtil("")).isInstanceOf(WeakKeyException.class);
	}

}
