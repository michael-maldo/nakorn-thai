package au.com.nakornthai.menu.managecombo;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/staff/menu/combos")
@RequiredArgsConstructor
public class ComboMealController {
    private final ComboMealService service;

    @GetMapping
    ResponseEntity<List<ComboMealService.View>> list() { return response(200, service.list()); }

    @GetMapping("/{id}")
    ResponseEntity<ComboMealService.View> get(@PathVariable UUID id) { return response(200, service.get(id)); }

    @GetMapping("/components")
    ResponseEntity<List<ComboMealService.Eligible>> components() { return response(200, service.eligible()); }

    @PostMapping("/preview")
    ResponseEntity<ComboMealService.View> preview(@Valid @RequestBody ComboMealRequest request) {
        return response(200, service.preview(request));
    }

    @PostMapping
    ResponseEntity<ComboMealService.View> create(@Valid @RequestBody ComboMealRequest request) {
        return response(201, service.save(null, request));
    }

    @PutMapping("/{id}")
    ResponseEntity<ComboMealService.View> update(@PathVariable UUID id, @Valid @RequestBody ComboMealRequest request) {
        return response(200, service.save(id, request));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id, @RequestParam long version) { service.delete(id, version); }

    private static <T> ResponseEntity<T> response(int status, T value) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(value);
    }
}
