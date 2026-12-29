package com.expense.notificationservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.expense.notificationservice.entity.DeviceToken;
import com.expense.notificationservice.repository.DeviceTokenRepository;
import com.expense.notificationservice.service.NotificationService;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:notification", "spring.datasource.username=sa",
		"spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
		"spring.kafka.listener.auto-startup=false", "eureka.client.enabled=false",
		"management.health.mail.enabled=false",
		"jwt.secret=" + NotificationServiceApplicationTests.SECRET })
@AutoConfigureMockMvc
class NotificationServiceApplicationTests {

	static final String SECRET = "test-only-signing-key-0123456789abcdef";
	static final long ASHA = 1, RAVI = 2;

	@Autowired
	MockMvc mvc;
	@Autowired
	NotificationService service;
	@Autowired
	DeviceTokenRepository tokens;
	@MockitoBean
	JavaMailSender mail;
	@MockitoBean
	FirebaseApp firebase;

	static String token(String secret, Long userId, long expiresInMillis) {
		return Jwts.builder().setSubject("someone@test").claim("userId", userId)
				.setExpiration(new Date(System.currentTimeMillis() + expiresInMillis))
				.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
	}

	ResultActions register(String authorization, long userId, String phone) throws Exception {
		MockHttpServletRequestBuilder request = post("/api/notifications/register-device")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"userId\":" + userId + ",\"token\":\"" + phone + "\"}");
		if (authorization != null)
			request.header("Authorization", authorization);
		return mvc.perform(request);
	}

	@Test
	void peopleCanOnlyRegisterTheirOwnPhone() throws Exception {
		register("Bearer " + token(SECRET, ASHA, 60_000), ASHA, "asha-phone").andExpect(status().isOk())
				.andExpect(content().string("Token saved to Database"));

		String[] bad = { null, "Bearer nonsense",
				"Bearer " + token("some-other-signing-key-0123456789abcdef", ASHA, 60_000),
				"Bearer " + token(SECRET, ASHA, -1000), "Bearer " + token(SECRET, null, 60_000) };
		for (String authorization : bad)
			register(authorization, ASHA, "ravi-phone").andExpect(status().isUnauthorized());
		register("Bearer " + token(SECRET, RAVI, 60_000), ASHA, "ravi-phone").andExpect(status().isForbidden());

		assertThat(tokens.findById(ASHA).orElseThrow().getFcmToken()).isEqualTo("asha-phone");
	}

	@Test
	void groupAddEventSendsAPush() throws Exception {
		tokens.save(new DeviceToken(2L, "phone"));
		FirebaseMessaging messaging = mock(FirebaseMessaging.class);
		try (MockedStatic<FirebaseMessaging> firebaseMessaging = mockStatic(FirebaseMessaging.class)) {
			firebaseMessaging.when(FirebaseMessaging::getInstance).thenReturn(messaging);
			service.handleGroupAddEvent(
					"{\"name\":\"Ravi\",\"groupName\":\"Goa\",\"addedBy\":\"Asha\",\"targetUserId\":2}");
		}
		verify(messaging).send(any());
	}

	@Test
	void inviteEventSendsAnEmail() {
		service.handleInviteEvent("{\"email\":\"ravi@test\",\"name\":\"Ravi\"}");

		ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
		verify(mail).send(sent.capture());
		assertThat(sent.getValue().getTo()).containsExactly("ravi@test");
	}

}
