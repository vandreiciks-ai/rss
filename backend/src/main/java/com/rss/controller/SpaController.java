package com.rss.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The frontend is a single page app bundled in the WAR (classpath:/static). Its page URLs are
 * real paths, so a direct visit or reload of e.g. /rss/topic/Music must return index.html;
 * the app then shows the right page. "/" is served by Spring Boot's welcome page.
 */
@Controller
public class SpaController {

    @GetMapping({"/reader", "/reader/**", "/topic/**", "/source/**", "/my", "/my/**", "/faq"})
    public String page() {
        return "forward:/index.html";
    }
}
