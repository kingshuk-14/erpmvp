package com.alphaxine.alphavyne.platform.iam.internal;

import com.alphaxine.alphavyne.platform.security.RequireAuthenticated;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Translation bundles for the signed-in person's screens (PLATFORM-083/084). */
@RestController
@RequestMapping("/api/me/translations")
public class TranslationController {
    private final TranslationService translations;

    public TranslationController(TranslationService translations) { this.translations = translations; }

    @GetMapping("")
    @RequireAuthenticated
    public List<String> languages() { return translations.languages(); }

    @GetMapping("/{language}")
    @RequireAuthenticated
    public Map<String, Object> bundle(@PathVariable("language") String language) { return translations.bundle(language); }
}
