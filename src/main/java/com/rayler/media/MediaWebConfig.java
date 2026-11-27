package com.rayler.media;
import org.springframework.context.annotation.Configuration; import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry; import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
@Configuration
public class MediaWebConfig implements WebMvcConfigurer {
 private final MediaStorageService media;
 public MediaWebConfig(MediaStorageService media){this.media=media;}
 @Override public void addResourceHandlers(ResourceHandlerRegistry registry){
  String location=media.root().toUri().toString();
  registry.addResourceHandler("/media/**").addResourceLocations(location).setCachePeriod(86400);
 }
}
