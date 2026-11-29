package iuh.fit.laven.controller;

import org.springframework.http.MediaType;
import iuh.fit.laven.model.Color;
import iuh.fit.laven.service.ColorService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(value = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class ColorController {
    private final ColorService colorService;

    public ColorController(ColorService colorService) {
        this.colorService = colorService;
    }

    private volatile List<Color> cachedPublicColors;
    private volatile long publicColorsCachedAtMs;

    @GetMapping("/public/colors")
    public List<Color> getPublicColors(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String colorId,
        @RequestParam(required = false) String name
    ) {
        if (keyword == null && colorId == null && name == null) {
            long now = System.currentTimeMillis();
            if (cachedPublicColors != null && now - publicColorsCachedAtMs < 120_000L) {
                return cachedPublicColors;
            }
            List<Color> fresh = colorService.search(null, null, null);
            cachedPublicColors = fresh;
            publicColorsCachedAtMs = now;
            return fresh;
        }
        return colorService.search(keyword, colorId, name);
    }

    @GetMapping("/staff/colors")
    public List<Color> getColors(
        @RequestParam(required = false) String keyword,
        @RequestParam(required = false) String colorId,
        @RequestParam(required = false) String name
    ) {
        return colorService.search(keyword, colorId, name);
    }

    @PostMapping("/staff/colors")
    public Color createColor(@Valid @RequestBody Color color) {
        Color created = colorService.create(color);
        cachedPublicColors = null;
        return created;
    }

    @PutMapping("/staff/colors/{colorId}")
    public Color updateColor(
        @PathVariable String colorId,
        @Valid @RequestBody Color color
    ) {
        Color updated = colorService.update(colorId, color);
        cachedPublicColors = null;
        return updated;
    }
}
