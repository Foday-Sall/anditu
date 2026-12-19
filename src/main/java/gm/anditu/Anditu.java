package gm.anditu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class Anditu {
  public static void main(String[] args) throws IOException {
    // the SQLite file needs its folder before the datasource starts
    Files.createDirectories(Path.of(System.getenv().getOrDefault("ANDITU_DATA_DIR", "data")));
    SpringApplication.run(Anditu.class, args);
  }
}
