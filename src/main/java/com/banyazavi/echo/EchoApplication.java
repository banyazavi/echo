package com.banyazavi.echo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.tomcat.TomcatConnectorCustomizer;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;

// Without its error page, /error is echoed like any other path
@SpringBootApplication(exclude = ErrorMvcAutoConfiguration.class)
public class EchoApplication {

  public static void main(String[] args) {
    SpringApplication.run(EchoApplication.class, args);
  }

  /** Tomcat rejects these requests by default, but here they should be shown as received. */
  @Bean
  TomcatConnectorCustomizer acceptUnusualRequests() {
    return connector -> {
      connector.setEncodedSolidusHandling("passthrough");
      connector.setEncodedReverseSolidusHandling("passthrough");
      connector.setAllowTrace(true);
    };
  }

}
