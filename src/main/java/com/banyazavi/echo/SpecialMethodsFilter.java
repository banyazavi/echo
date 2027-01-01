package com.banyazavi.echo;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/** Spring answers OPTIONS and TRACE requests by itself; here they are echoed like any other. */
@Component
public class SpecialMethodsFilter extends OncePerRequestFilter {

  private final EchoController controller;
  private final JsonMapper jsonMapper;

  public SpecialMethodsFilter(EchoController controller, JsonMapper jsonMapper) {
    this.controller = controller;
    this.jsonMapper = jsonMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getMethod().equals("OPTIONS") && !request.getMethod().equals("TRACE");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain chain) throws ServletException, IOException {
    try {
      ResponseEntity<Object> echo = controller.echo(request);
      response.setStatus(echo.getStatusCode().value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      jsonMapper.writeValue(response.getOutputStream(), echo.getBody());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new ServletException(ex);
    }
  }
}
