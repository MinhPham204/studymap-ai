package com.techmap.aiservice.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

  @Value("${server.port:8085}")
  private String serverPort;

  @Bean
  public OpenAPI customOpenAPI() {
    return new OpenAPI()
        .info(new Info()
            .title("StudyMap AI Service API")
            .version("1.0.0")
            .description("""
                ## AI Service API Documentation

                This service provides AI-powered features for the StudyMap Roadmap application:

                ### Features:
                - **Quiz Generation**: Generate quiz questions based on roadmap topics
                - **Node Summary**: Summarize node content using AI
                - **Node Chat**: Interactive Q&A with node content as context

                ### Authentication:
                All endpoints require JWT Bearer token authentication.
                """)
            .contact(new Contact()
                .name("StudyMap Team")
                .email("support@memap.ai")
                .url("https://memap.ai"))
            .license(new License()
                .name("MIT License")
                .url("https://opensource.org/licenses/MIT")))
        .servers(List.of(
            new Server()
                .url("http://localhost:" + serverPort)
                .description("Local Development Server"),
            new Server()
                .url("https://api.memap.ai")
                .description("Production Server")))
        .components(new Components()
            .addSecuritySchemes("bearerAuth", new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Enter your JWT token")))
        .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
  }
}
