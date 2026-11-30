package dev.techlabs.staffplatform.ordering.data;
import dev.techlabs.staffplatform.ordering.model.*;
import java.io.IOException;
import java.util.List;
public interface OrderRepository {
  List<Order> load() throws IOException;
  Order detail(String id) throws IOException;
  void mutate(OrderDraft draft,long principal) throws IOException;
}
