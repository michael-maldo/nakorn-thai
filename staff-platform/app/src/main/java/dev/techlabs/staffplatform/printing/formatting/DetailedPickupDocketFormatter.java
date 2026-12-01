package dev.techlabs.staffplatform.printing.formatting;

import android.os.Build;
import dev.techlabs.staffplatform.ordering.model.Order;
import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.ColumnMode;
import dev.techlabs.staffplatform.printing.formatting.TypographyComparisonDocketFormatter.RasterRenderer;
import dev.techlabs.staffplatform.ordering.model.OrderCombo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.techlabs.staffplatform.printing.driver.EscPosPrinterDriver;
import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Pickup docket using only information present in the authoritative order snapshot. */
public final class DetailedPickupDocketFormatter {
  private static final byte ESC=0x1b;
  private static final byte[] CUT={0x1d,0x56,0x42,0};
  private DetailedPickupDocketFormatter() {}

  enum Copy { STANDARD, FOH, KITCHEN }

  public static byte[] format(PrinterProfile profile, Order order) {
    return formatCopy(profile, order, Copy.STANDARD);
  }

  public static byte[] formatFoh(PrinterProfile profile, Order order) {
    return formatCopy(profile, order, Copy.FOH);
  }

  public static byte[] formatKitchen(PrinterProfile profile, Order order) {
    return formatCopy(profile, order, Copy.KITCHEN);
  }

  private static byte[] formatCopy(PrinterProfile profile, Order order, Copy copy) {
    return format(profile, order, Build.VERSION.SDK_INT >= 28
        ? TypographyComparisonDocketFormatter::drawRaster : null, copy);
  }

  static byte[] format(PrinterProfile profile, Order order, RasterRenderer renderer) {
    return format(profile, order, renderer, Copy.STANDARD);
  }

  static byte[] format(PrinterProfile profile, Order order, RasterRenderer renderer, Copy copy) {
    boolean financial = copy != Copy.KITCHEN;
    if (profile==null || order==null || !new EscPosPrinterDriver().canPrint(profile))
      throw new IllegalArgumentException("A confirmed ESC/POS printer and order are required");
    int width=profile.paperWidth==80?48:32;
    ZoneId zone=ZoneId.of(profile.timezone);
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    command(out,ESC,'@'); align(out,0); bold(out,false);
    boolean enhanced=profile.tmM30iiTypographyConfirmed;
    // Column mode is chosen per diagnostic, not stored in the profile. Use the byte-aligned
    // width that fits both Epson modes: 416 dots at 58 mm and 544 dots at 80 mm.
    int rasterWidth = enhanced && renderer != null
        ? TypographyComparisonDocketFormatter.printableWidth(profile.paperWidth, ColumnMode.ALTERNATE) : 0;
    if(enhanced) enhancedHeader(out,width,available(order.customerName),
        "#"+available(order.reference),available(order.fulfilment));
    else {
      divider(out,width); bold(out,true);
      pair(out,width,available(order.customerName),available(order.fulfilment));
      wrapped(out,width,"#"+available(order.reference),"");
      bold(out,false); divider(out,width);
    }
    if (copy != Copy.STANDARD) {
      bold(out,true);
      line(out,copy == Copy.FOH ? "FOH COPY" : "KITCHEN COPY");
      bold(out,false);
    }
    if (present(order.estimatedReadyAt))
      emphasizedValuePair(out,width,"Pickup time",time(order.estimatedReadyAt,zone,"d MMM h:mm a"));
    if (financial) {
      emphasizedValuePair(out,width,"Payment status",paymentStatus(order));
      if (present(order.paymentMethod)) pair(out,width,"Payment method",order.paymentMethod.replace('_',' '));
      if (present(order.paymentReference)) pair(out,width,"Payment reference",order.paymentReference);
      if (present(order.currency)) pair(out,width,"Currency",order.currency);
    }
    divider(out,width);
    for (OrderCombo combo : order.comboLines()) {
      // An override is a single package price. Its discount has no component allocation.
      long choices = financial ? comboChoiceTotal(combo) : 0;
      boolean split = financial && combo.overridePriceMinor == null && choices <= combo.lineTotalMinor;
      long base = split ? combo.lineTotalMinor - choices : combo.lineTotalMinor;
      printedItem(out,width,enhanced,ComboDocketLines.heading(combo),financial ? money(base,order.currency) : "",rasterWidth,renderer);
      if (financial) each(out,width,base,combo.quantity,order.currency);
      for (OrderCombo.Component component : combo.components()) {
        wrapped(out,width,"    "+component.quantity+" x "+available(component.itemName),"    ");
        if (present(component.variationName)) wrapped(out,width,"      "+component.variationName,"      ");
        List<Choice> options = new ArrayList<>();
        for (OrderCombo.Option option : component.options()) {
          options.add(new Choice(option.groupName,option.name,option.quantity,
              financial ? choiceAmount(option.deltaMinor,option.quantity,split,order.currency) : ""));
        }
        printChoices(out,width,rasterWidth,renderer,options,"      ");
      }
      line(out,"");
    }
    if (order.items != null) for (Order.Line item : order.items) {
      if (item == null) continue;
      List<Order.Option> selected = item.selectedOptions == null ? List.of() : item.selectedOptions;
      long choices = financial ? ordinaryChoiceTotal(item.quantity, selected) : 0;
      boolean split = financial && item.lineTotalMinor != null && choices <= item.lineTotalMinor;
      Long base = item.lineTotalMinor;
      if (split) base = base - choices;
      printedItem(out,width,enhanced,item.quantity+" x "+available(item.dishName),
          !financial ? "" : base == null ? "Unavailable" : money(base,order.currency),rasterWidth,renderer);
      if (financial && base != null) each(out,width,base,item.quantity,order.currency);
      if (present(item.variationName)) wrapped(out,width,"    "+item.variationName,"    ");
      List<Choice> options = new ArrayList<>();
      for (Order.Option option : selected) {
        if (option == null) continue;
        int units = Math.multiplyExact(item.quantity,option.quantity);
        options.add(new Choice(option.optionGroupName,option.optionName,units,
            financial ? choiceAmount(option.priceDeltaMinor,units,split,order.currency) : ""));
      }
      printChoices(out,width,rasterWidth,renderer,options,"    ");
      line(out,"");
    }
    if (financial) {
      divider(out,width);
      Order.FinancialSnapshot snapshot = order.financialSnapshot;
      Long base = snapshot != null && snapshot.baseTotalMinor != null ? snapshot.baseTotalMinor : order.subtotalMinor;
      if (base != null && order.subtotalMinor != null && !base.equals(order.subtotalMinor)) {
        pair(out,width,"Order adjustment",money(Math.subtractExact(base,order.subtotalMinor),order.currency));
      }
      if (base != null) pair(out,width,"Subtotal",money(base,order.currency));
      if (snapshot != null && snapshot.holidaySurchargeMinor != null && snapshot.holidaySurchargeMinor > 0) {
        if (present(snapshot.holidayName)) wrapped(out,width,snapshot.holidayName,"");
        String rate = snapshot.holidaySurchargePercentage == null ? ""
            : " ("+snapshot.holidaySurchargePercentage.stripTrailingZeros().toPlainString()+"%)";
        pair(out,width,"Holiday surcharge"+rate,money(snapshot.holidaySurchargeMinor,order.currency));
      }
      String total=money(order.totalMinor,order.currency);
      boolean largeTotal=enhanced && total.length()+6<=width/2;
      if(largeTotal) EscPosTypography.size(out,0x11);
      bold(out,true);pair(out,largeTotal?width/2:width,"Total",total);bold(out,false);
      if(largeTotal) EscPosTypography.size(out,0);
      pair(out,width,"Paid","Unavailable");pair(out,width,"Amount due","Unavailable");
      divider(out,width);
      bold(out,true);line(out,"Customer name");bold(out,false);
      wrapped(out,width,available(order.customerName),"");
      line(out,"");bold(out,true);line(out,"Phone number");bold(out,false);
      wrapped(out,width,available(order.phone),"");
      if (present(order.email)) pair(out,width,"Email",order.email);
    }
    if(present(order.notes)) {
      line(out,"");bold(out,true);line(out,"Order instructions");bold(out,false);
      wrapped(out,width,order.notes,"");
    }
    divider(out,width);align(out,1);
    wrapped(out,width,"Order placed "+time(order.createdAt,zone,"d MMM uuuu h:mm a"),"");
    align(out,0);bold(out,false);line(out,"");
    out.write(CUT,0,CUT.length);
    return out.toByteArray();
  }
  private static long ordinaryChoiceTotal(int itemQuantity, List<Order.Option> options) {
    long total = 0;
    for (Order.Option option : options) {
      if (option != null) {
        total = Math.addExact(total, Math.multiplyExact(option.priceDeltaMinor,
            Math.multiplyExact(itemQuantity,option.quantity)));
      }
    }
    return total;
  }

  private static long comboChoiceTotal(OrderCombo combo) {
    long total = 0;
    for (OrderCombo.Component component : combo.components()) {
      for (OrderCombo.Option option : component.options()) {
        total = Math.addExact(total, Math.multiplyExact(option.deltaMinor,option.quantity));
      }
    }
    return total;
  }

  private static String choiceAmount(long delta, int quantity, boolean split, String currency) {
    return split || delta == 0 ? money(Math.multiplyExact(delta,quantity),currency) : "Included";
  }

  private static void each(ByteArrayOutputStream out, int width, long extended, int quantity, String currency) {
    if (quantity > 1 && extended % quantity == 0) {
      wrapped(out,width,"    "+money(extended/quantity,currency)+" each","    ");
    }
  }

  private static final class Choice {
    final String group, name, amount;
    final int quantity;

    Choice(String group, String name, int quantity, String amount) {
      this.group = group;
      this.name = name;
      this.quantity = quantity;
      this.amount = amount;
    }
  }

  private static void printChoices(ByteArrayOutputStream out, int width, int rasterWidth,
      RasterRenderer renderer, List<Choice> options, String indent) {
    Map<String,List<Choice>> groups = new LinkedHashMap<>();
    for (Choice option : options) {
      String heading = present(option.group) ? option.group : "Choices";
      groups.computeIfAbsent(heading, ignored -> new ArrayList<>()).add(option);
    }
    groups.forEach((heading, choices) -> {
      supporting(out,width,rasterWidth,renderer,indent+heading.toUpperCase(Locale.ROOT),"",indent);
      String nested = indent+"    ";
      for (Choice choice : choices) {
        supporting(out,width,rasterWidth,renderer,nested+choice.quantity+" x "+available(choice.name),
            choice.amount,nested);
      }
    });
  }

  private static void supporting(ByteArrayOutputStream out, int width, int rasterWidth,
      RasterRenderer renderer, String text, String price, String indent) {
    if (rasterWidth > 0) {
      renderer.write(out,rasterWidth,clean(text),clean(price),22,400);
      TypographyComparisonDocketFormatter.reset(out);
    } else if (price.isEmpty() || text.length()+price.length()+1 > width) {
      wrapped(out,width,text,indent);
      if (!price.isEmpty()) line(out,spaces(Math.max(0,width-price.length()))+clean(price));
    } else {
      pair(out,width,text,price);
    }
  }

  private static void printedItem(ByteArrayOutputStream out,int width,boolean enhanced,String name,String price,
      int rasterWidth, RasterRenderer renderer) {
    if (rasterWidth > 0) {
      renderer.write(out, rasterWidth, clean(name), clean(price),
          TypographyComparisonDocketFormatter.S5_SIZE, TypographyComparisonDocketFormatter.S5_WEIGHT);
      TypographyComparisonDocketFormatter.reset(out);
      return;
    }
    int columns = enhanced ? width/2 : width;
    if (enhanced) EscPosTypography.size(out,EscPosTypography.DOUBLE_WIDTH);
    bold(out,true);
    if (enhanced && !price.isEmpty() && name.length() + price.length() + 1 > columns) {
      wrapped(out,columns,name,"    ");
      if (price.length() <= columns) line(out,spaces(columns-price.length())+price);
      else wrapped(out,columns,price,"");
    } else {
      itemLine(out,columns,name,price);
    }
    bold(out,false);
    if (enhanced) EscPosTypography.size(out,0);
  }

  private static void enhancedHeader(ByteArrayOutputStream out,int width,String customer,String reference,String fulfilment) {
    int columns=width/2;
    EscPosTypography.fontA(out);EscPosTypography.size(out,0x11);
    // Font A is 24 dots high; 48 dots accommodates double-height lines.
    EscPosTypography.command(out,ESC,'3',48);
    EscPosTypography.reverse(out,true);bold(out,false);
    String name=clean(customer),type=clean(fulfilment);
    if(name.length()+type.length()+3<=columns) headerRow(out,columns,name,type);
    else {
      for(String part:chunks(name,columns-2)) headerRow(out,columns,part,"");
      for(String part:chunks(type,columns-2)) headerRow(out,columns,"",part);
    }
    for(String part:chunks(clean(reference),columns-2)) headerRow(out,columns,part,"");
    EscPosTypography.reverse(out,false);EscPosTypography.size(out,0);
    bold(out,false);command(out,ESC,'2');align(out,0);
  }
  private static void headerRow(ByteArrayOutputStream out,int columns,String left,String right) {
    bytes(out," "+left);
    bytes(out,spaces(columns-2-left.length()-right.length()));
    if(!right.isEmpty()){bold(out,true);bytes(out,right);bold(out,false);}
    bytes(out," ");out.write('\n');
  }
  private static java.util.List<String> chunks(String value,int width) {
    java.util.List<String> parts=new java.util.ArrayList<>();
    if(value.isEmpty()){parts.add("");return parts;}
    int pos=0;
    while(pos<value.length()){
      int end=Math.min(value.length(),pos+width);
      if(end<value.length()){int split=value.lastIndexOf(' ',end);if(split>pos)end=split;}
      parts.add(value.substring(pos,end));
      pos=end;while(pos<value.length()&&value.charAt(pos)==' ')pos++;
    }
    return parts;
  }
  private static String paymentStatus(Order o) {
    if(o.paymentReviewRequired)return "REVIEW REQUIRED";
    if(present(o.refundStatus) && !"NONE".equals(o.refundStatus))return "REFUND "+clean(o.refundStatus.replace('_',' '));
    if(present(o.paymentStatus))return clean(o.paymentStatus.replace('_',' '));
    if(present(o.paidAt) && (o.refundStatus==null || "NONE".equals(o.refundStatus)))return "PAID";
    if("PAY_AT_RESTAURANT".equals(o.paymentMethod))return "PAYMENT DUE";
    return "UNVERIFIED";
  }
  private static String money(long minor,String currency) {
    String code=present(currency)?clean(currency):"";
    String prefix="AUD".equalsIgnoreCase(code)?"$":code.isEmpty()?"":code+" ";
    BigDecimal amount = BigDecimal.valueOf(minor,2);
    return (minor < 0 ? "-" : "")+prefix+amount.abs().toPlainString();
  }
  private static String time(String value,ZoneId zone,String pattern) {
    try{return DateTimeFormatter.ofPattern(pattern,Locale.ENGLISH).withZone(zone).format(Instant.parse(value));}
    catch(Exception e){return "Unavailable";}
  }
  private static void itemLine(ByteArrayOutputStream out,int width,String name,String price) {
    name=clean(name);price=clean(price);
    if(price.isEmpty()) {wrapped(out,width,name,"    ");return;}
    if(price.length()>=width-5) {wrapped(out,width,name,"    ");wrapped(out,width,price,"    ");return;}
    int available=width-price.length()-1;
    if(name.length()<=available) {line(out,name+spaces(width-name.length()-price.length())+price);return;}
    int split=name.lastIndexOf(' ',available);
    if(split<1)split=available;
    String first=name.substring(0,split);
    line(out,first+spaces(width-first.length()-price.length())+price);
    String rest=name.substring(split).trim();
    if(!rest.isEmpty())wrapped(out,width,"    "+rest,"    ");
  }
  private static void emphasizedValuePair(ByteArrayOutputStream out,int width,String left,String right) {
    left=clean(left);right=clean(right);
    if(left.length()+right.length()+1<=width) {
      bytes(out,left+spaces(width-left.length()-right.length()));
      bold(out,true);bytes(out,right);bold(out,false);out.write('\n');
    } else {
      wrapped(out,width,left,"");bold(out,true);wrapped(out,width,right,"");bold(out,false);
    }
  }
  private static void bytes(ByteArrayOutputStream out,String s) {
    byte[] b=clean(s).getBytes(StandardCharsets.US_ASCII);out.write(b,0,b.length);
  }
  private static void pair(ByteArrayOutputStream out,int width,String left,String right) {
    left=clean(left);right=clean(right);
    if(left.length()+right.length()+1<=width)line(out,left+spaces(width-left.length()-right.length())+right);
    else {wrapped(out,width,left,"");wrapped(out,width,right,"");}
  }
  private static void wrapped(ByteArrayOutputStream out,int width,String value,String continuation) {
    String s=clean(value),prefix="";
    int offset=0;
    if(s.isEmpty()){line(out,"");return;}
    while(offset<s.length()) {
      int max=width-prefix.length(), end=Math.min(s.length(),offset+max);
      if(end<s.length()) {int split=s.lastIndexOf(' ',end);if(split>offset)end=split;}
      line(out,prefix+s.substring(offset,end));
      offset=end;while(offset<s.length() && s.charAt(offset)==' ')offset++;
      prefix=continuation;
    }
  }
  private static String available(String value){return present(value)?value:"Unavailable";}
  private static boolean present(String s){return s!=null&&!s.trim().isEmpty();}
  private static String clean(String s){
    if(s==null)return "";
    StringBuilder b=new StringBuilder();
    for(int i=0;i<s.length();i++){char c=s.charAt(i);b.append(c>=32&&c<=126?c:'?');}
    return b.toString();
  }
  private static String spaces(int n){return repeat(' ',n);}
  private static String repeat(char c,int n){StringBuilder b=new StringBuilder();for(int i=0;i<n;i++)b.append(c);return b.toString();}
  private static void divider(ByteArrayOutputStream out,int width){line(out,repeat('-',width));}
  private static void line(ByteArrayOutputStream out,String s){byte[] b=clean(s).getBytes(StandardCharsets.US_ASCII);out.write(b,0,b.length);out.write('\n');}
  private static void command(ByteArrayOutputStream out,int first,int second){out.write(first);out.write(second);}
  private static void bold(ByteArrayOutputStream out,boolean enabled){out.write(ESC);out.write('E');out.write(enabled?1:0);}
  private static void align(ByteArrayOutputStream out,int value){out.write(ESC);out.write('a');out.write(value);}
}
