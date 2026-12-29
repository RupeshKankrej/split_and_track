package com.expense.notificationservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.expense.notificationservice.entity.DeviceToken;
import com.expense.notificationservice.repository.DeviceTokenRepository;
import com.expense.notificationservice.service.NotificationService;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

@SpringBootTest(properties = {
		"spring.datasource.url=jdbc:h2:mem:notification", "spring.datasource.username=sa",
		"spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
		"spring.kafka.listener.auto-startup=false", "eureka.client.enabled=false",
		"management.health.mail.enabled=false" })
class NotificationServiceApplicationTests {

	@Autowired
	NotificationService service;
	@Autowired
	DeviceTokenRepository tokens;
	@MockitoBean
	JavaMailSender mail;
	@MockitoBean
	FirebaseApp firebase;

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
