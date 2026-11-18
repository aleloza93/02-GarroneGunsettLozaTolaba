package com.tuti;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(classes = com.tuti.daos.Application.class, properties = "spring.datasource.url=jdbc:h2:mem:arranque-test;MODE=MySQL;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
class ApplicationTests {

	@Test
	void contextLoads() {
	}

}
