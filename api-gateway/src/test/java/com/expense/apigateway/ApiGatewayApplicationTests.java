package com.expense.apigateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;

@SpringBootTest(properties = { "eureka.client.enabled=false",
		"spring.cloud.discovery.client.simple.instances.auditservice[0].uri=http://localhost:8084" })
class ApiGatewayApplicationTests {

	@Autowired
	RouteLocator routes;

	@Test
	void onlyTheListedRoutesAreReachable() {
		assertThat(routes.getRoutes().map(Route::getId).collectList().block())
				.containsExactlyInAnyOrder("identity-service", "expense-service", "notification-service");
	}

}
