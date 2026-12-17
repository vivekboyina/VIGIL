package com.vigil;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class VigilApplication {
    public static void main(String[] args) {
        var application = new SpringApplication(VigilApplication.class);
        application.addInitializers(context -> ProductionConfiguration.verify(context.getEnvironment()));
        application.run(args);
    }
}
