package au.com.nakornthai.restaurant.testimonials;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
class TestimonialController {
    private static final String STAFF = "/api/staff/restaurant/testimonials";
    private final TestimonialService service;

    TestimonialController(TestimonialService service) { this.service = service; }

    @GetMapping("/api/public/testimonials")
    ResponseEntity<TestimonialService.Feed> feed() { return noStore(service.feed()); }

    @GetMapping(STAFF)
    ResponseEntity<TestimonialService.Workspace> workspace() { return noStore(service.workspace()); }

    @PostMapping(STAFF)
    ResponseEntity<TestimonialService.Workspace> create(@Valid @RequestBody TestimonialService.Create request, Authentication staff) {
        return noStore(service.create(request, staff.getName()));
    }

    record Selection(@NotNull Boolean selected) {}

    @PostMapping(STAFF + "/{id}/selection")
    ResponseEntity<TestimonialService.Workspace> select(@PathVariable UUID id, @Valid @RequestBody Selection selection, Authentication staff) {
        return noStore(service.select(id, selection.selected(), staff.getName()));
    }

    @PostMapping(STAFF + "/{id}/withdraw")
    ResponseEntity<TestimonialService.Workspace> withdraw(@PathVariable UUID id, Authentication staff) {
        return noStore(service.withdraw(id, staff.getName()));
    }

    @PostMapping(STAFF + "/{id}/delete")
    ResponseEntity<TestimonialService.Workspace> delete(@PathVariable UUID id, Authentication staff) {
        return noStore(service.delete(id, staff.getName()));
    }

    @PutMapping(STAFF + "/settings")
    ResponseEntity<TestimonialService.Workspace> save(@RequestBody TestimonialService.Settings settings, Authentication staff) {
        return noStore(service.save(settings, staff.getName()));
    }

    private static <T> ResponseEntity<T> noStore(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
}
