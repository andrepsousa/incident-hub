package com.andrepereira.incidenthub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;

@SpringBootTest
@ActiveProfiles("test")
// Real beans only: no Mockito listeners or runtime agent attachment are needed.
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentHubApplicationTests {

	@Test
	void contextLoads() {
	}

}
