package net.lab1024.sa.admin.module.business.quant.analysis.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

@Configuration
@PropertySource(value = "classpath:choice.yaml", factory = ChoiceYamlPropertySourceFactory.class)
public class ChoiceConfiguration {
}
