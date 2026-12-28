package gm.anditu.web;

import gm.anditu.dreams.DreamsPage;
import gm.anditu.logins.LoginsPage;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns a refused form on the dashboard into the sentence shown on the screen. */
@RestControllerAdvice(assignableTypes = {Admin.class, LoginsPage.class, ProfilePage.class, DreamsPage.class})
public class DashboardErrors {
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, String>> bad(IllegalArgumentException e) {
    return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
  }
}
