package com.rss.dto;

import java.util.List;

/** Home page: every topic as a section, in the fixed topic order. */
public record HomeDto(List<SectionDto> sections) {
}
