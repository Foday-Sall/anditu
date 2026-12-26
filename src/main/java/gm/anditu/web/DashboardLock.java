package gm.anditu.web;

import gm.anditu.Settings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The dashboard's lock. It guards the address, not one class, so a new dashboard page cannot be left open by mistake. */
@Component
public class DashboardLock implements HandlerInterceptor, WebMvcConfigurer {
  private final Settings s;
  private final LinkPort linkPort;
  private final LinkLogin login;
  // counted apart for the link and for SSH: a stranger on the link cannot lock the owner out of SSH
  private final int[] failures = new int[2];
  private final long[] lockedUntil = new long[2];

  public DashboardLock(Settings s, LinkPort linkPort, LinkLogin login) {
    this.s = s;
    this.linkPort = linkPort;
    this.login = login;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/admin/**");
  }

  @Override
  public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
    String got = header(req, "X-Admin-Password");
    if (!InetAddress.getByName(req.getRemoteAddr()).isLoopbackAddress() || s.adminPassword().length() < 8) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    boolean overLink = req.getLocalPort() == linkPort.number();
    checkPassword(got, overLink ? 1 : 0);
    if (overLink && !login.signedIn(header(req, "X-Session"))) secondLock(res, header(req, "X-Code"));
    return true;
  }

  private synchronized void checkPassword(String got, int side) {
    if (System.currentTimeMillis() < lockedUntil[side]) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    if (!MessageDigest.isEqual(got.getBytes(StandardCharsets.UTF_8), s.adminPassword().getBytes(StandardCharsets.UTF_8))) {
      // only real guesses count, or any web page could lock the owner out
      if (!got.isEmpty() && ++failures[side] >= 10) {
        failures[side] = 0;
        lockedUntil[side] = System.currentTimeMillis() + 300_000;
      }
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
    failures[side] = 0;
  }

  // the password is right, over the public link: it also takes the code from the bot
  private void secondLock(HttpServletResponse res, String code) {
    if (code.isEmpty() || code.equals("new")) {
      if (!code.isEmpty() && !login.send()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
      throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED);
    }
    String token = login.accept(code).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY));
    res.setHeader("X-Session", token);
  }

  private static String header(HttpServletRequest req, String name) {
    String value = req.getHeader(name);
    return value == null ? "" : value;
  }
}
