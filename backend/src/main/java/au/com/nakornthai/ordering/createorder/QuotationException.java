package au.com.nakornthai.ordering.createorder;

/** Safe, stable checkout conflict identifier; never includes token material. */
public class QuotationException extends RuntimeException {
    private final String code;
    public QuotationException(String code) {
        super("Please obtain and confirm a new quotation before ordering.");
        this.code = code;
    }
    public String code() { return code; }
}
