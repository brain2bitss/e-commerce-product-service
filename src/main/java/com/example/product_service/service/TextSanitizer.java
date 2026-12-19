package com.example.product_service.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

@Component
public class TextSanitizer {

    public String sanitizePlainDescription(String raw) {
        if (raw == null) {
            return null;
        }
        Document doc = Jsoup.parse(raw);
        doc.select("script,style,iframe,object,embed").remove();
        return doc.text().trim();
    }
}
