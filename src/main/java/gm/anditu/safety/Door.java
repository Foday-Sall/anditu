package gm.anditu.safety;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.util.regex.Pattern;
import gm.anditu.web.LinkPort;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Refuses requests from public addresses and huge ones, and shows the dashboard link nothing but the dashboard. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class Door extends OncePerRequestFilter {
  public static final long MAX_BODY = 2L * 1024 * 1024;
  // the raw address, with no dots or % in the api part, so nothing can climb out of it
  private static final Pattern DASHBOARD = Pattern.compile("/(admin/api/[a-z0-9/-]+|(fonts/|icons/)?[a-z0-9-]+\\.(html|js|css|svg|png|ico|woff2))?");
  private final LinkPort link;

  public Door(LinkPort link) {
    this.link = link;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
    res.setHeader("X-Frame-Options", "DENY");
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Referrer-Policy", "no-referrer");
    res.setHeader("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");
    if (!isNear(req.getRemoteAddr())) {
      res.setStatus(HttpServletResponse.SC_FORBIDDEN);
    } else if (req.getLocalPort() == link.number() && !DASHBOARD.matcher(req.getRequestURI()).matches()) {
      res.setStatus(HttpServletResponse.SC_NOT_FOUND);
    } else if (req.getContentLengthLong() > MAX_BODY) {
      res.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
    } else {
      chain.doFilter(new Limited(req), res);
    }
  }

  public static boolean isNear(String address) throws IOException {
    InetAddress a = InetAddress.getByName(address);
    boolean uniqueLocal = a.getAddress().length == 16 && (a.getAddress()[0] & 0xfe) == 0xfc;
    return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || uniqueLocal;
  }

  private static final class Limited extends HttpServletRequestWrapper {
    private ServletInputStream counted;

    Limited(HttpServletRequest req) {
      super(req);
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (counted == null) counted = new Counted(super.getInputStream());
      return counted;
    }
  }

  private static final class Counted extends ServletInputStream {
    private final ServletInputStream in;
    private long total;

    Counted(ServletInputStream in) {
      this.in = in;
    }

    @Override
    public int read() throws IOException {
      int b = in.read();
      if (b >= 0) count(1);
      return b;
    }

    @Override
    public int read(byte[] buffer, int from, int length) throws IOException {
      int n = in.read(buffer, from, length);
      if (n > 0) count(n);
      return n;
    }

    private void count(int n) throws IOException {
      if ((total += n) > MAX_BODY) throw new IOException("request too big");
    }

    @Override
    public boolean isFinished() {
      return in.isFinished();
    }

    @Override
    public boolean isReady() {
      return in.isReady();
    }

    @Override
    public void setReadListener(ReadListener listener) {
      in.setReadListener(listener);
    }
  }
}
