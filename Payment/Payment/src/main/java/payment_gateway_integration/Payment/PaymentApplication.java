package payment_gateway_integration.Payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.HashMap;
import java.util.Map;

@SpringBootApplication
public class PaymentApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(PaymentApplication.class);

		// Accept common MongoDB env variable names used across Render / Spring Boot 3 & 4 deployments.
		Map<String, Object> defaults = new HashMap<>();
		String mongoUri = firstNonBlank(
				System.getenv("SPRING_MONGODB_URI"),
				System.getenv("SPRING_DATA_MONGODB_URI"),
				System.getenv("MONGODB_URI")
		);
		if (mongoUri != null) {
			defaults.put("spring.mongodb.uri", mongoUri);
		}
		if (!defaults.isEmpty()) {
			app.setDefaultProperties(defaults);
		}

		app.run(args);
	}

	private static String firstNonBlank(String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return null;
	}
}
