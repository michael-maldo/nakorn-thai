# StaffPlatform printer recovery

The Android project is `staff-platform/`. The receipt trigger observes the authenticated
foreground order monitor. The first successful snapshot of a process or replacement
session establishes a silent baseline. A newly observed eligible NEW order starts a
three-copy batch. An observed unpaid order can become eligible while it is still NEW.
Authorization and current order detail are checked before transmission. Acceptance
can proceed independently and sends no additional docket. An explicit Reprint sends
one docket.

Polling normally runs every 15 seconds and backs off after failures. Closed-app
orders, orders already present in the first snapshot, and orders accepted before
the monitor sees them as NEW are outside the automatic recovery policy. A full
200-order snapshot pauses automatic detection and the monitor establishes a fresh
baseline when the queue shrinks. The app does not backfill orders missed during
these windows.

The SQLite ledger tracks three copies by backend and order ID on one device.
The shared printer serializer keeps automatic batches, manual reprints and diagnostics
from interleaving in the same process. Each transmission includes one partial cut.
An interrupted claim becomes outcome unknown when the app restarts. Incomplete or
uncertain batches are shown for review and are never automatically replayed.
Inspect physical output before choosing a manual reprint. A successful socket write
confirms transmission only. Two independently monitoring tablets can each print
the same order.

The existing schema-v1 profile store supports Kitchen, Detailed Online and Detailed
Pickup. The enhanced Detailed Pickup layout uses the profile's explicit Epson
TM-m30II typography confirmation. Check the actual package, signer, saved profile
and paper mode before attempting a tablet update or profile recovery.

## Supervised physical acceptance

Execute separately after approval, using controlled test orders and the intended printer.

1. Verify the tablet's existing saved profile before changing it. Confirm the authorized
   tablet build, enabled Kitchen assignment, LAN endpoint, port, model and ESC/POS driver.
2. Check connectivity, selected paper width and the printer's actual column mode.
3. With the operator's confirmation, print the Epson TM-m30II typography calibration.
   Check Font A, reverse fill, line spacing, enlarged examples, column rulers and the cut.
4. With StaffPlatform active and its first queue poll complete, submit an eligible
   synthetic pickup order and leave it NEW. Count exactly three fully readable dockets
   with a partial cut after each copy.
5. Check the order reference, customer and fulfilment information, ordinary items,
   quantities, modifiers and instructions. Include a combo-only order and a mixed order
   to verify combo names and expanded components and modifiers.
6. Check subtotal, holiday surcharge amount, payment method and status, safe payment
   reference when present, and final total against the order details. Verify that a NEW
   docket has no staff-assigned pickup estimate.
7. Accept the order. Observe no fourth automatic copy. Use Reprint once and confirm
   exactly one additional copy.
