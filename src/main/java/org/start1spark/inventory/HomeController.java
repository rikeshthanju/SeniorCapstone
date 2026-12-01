package org.start1spark.inventory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

// Connects the inventory pages to PostgreSQL.
@Controller
public class HomeController {
    private final JdbcTemplate db;



    private static final List<String> GENDERS =
            List.of("Mens", "Womens", "Youth(Boys)", "Youth(Girls)", "N/A");

    private static final List<String> COLORS = List.of(
            "Red", "Yellow", "Green", "Blue", "Light Blue", "Orange", "Purple",
            "Pink", "Black", "White", "Gray", "Brown", "Mixed", "N/A");

    private static final List<String> CLOTHING = List.of(
            "YXS", "YS", "YM", "YL", "YXL", "XS", "S", "M", "L",
            "XL", "2XL", "3XL", "4XL");

    private static final List<String> NUMERIC = numericSizes();

    // Spring supplies the database connection used by this controller.
    public HomeController(JdbcTemplate db) {
        this.db = db;
    }

    // Build whole sizes through 46 and half sizes through 13.5.
    private static List<String> numericSizes() {
        var sizes = new ArrayList<String>();
        for (int number = 1; number <= 46; number++) {
            sizes.add(String.valueOf(number));
            if (number <= 13) {
                sizes.add(number + ".5");
            }
        }
        return List.copyOf(sizes);
    }

    // Show a form error when a submitted value fails a check.
    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }

    // Trim text and store an empty optional field as null.
    private static String clean(String value, int limit) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String result = value.strip();
        require(result.length() <= limit, "Text exceeds the field length limit.");
        return result;
    }

    // Check that a value fits the database's dollar amount field.
    private static void money(BigDecimal value) {
        require(value == null || (
                        value.signum() >= 0
                        && value.scale() <= 2
                        && value.compareTo(new BigDecimal("10000000000")) < 0),
                "Enter a valid dollar amount.");
    }

    // Find one database record or show a record-not-found message.
    private Map<String, Object> one(String sql, Object... args) {
        var rows = db.queryForList(sql, args);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Record not found.");
        }
        return rows.getFirst();
    }

    // Tell each page whether the signed-in user is an admin.
    @ModelAttribute("admin")
    boolean admin(HttpServletRequest request) {
        return request.isUserInRole("ADMIN");
    }

    // Give each form a unique ID to catch duplicate submissions.
    @ModelAttribute("submission")
    UUID submissionKey() {
        return UUID.randomUUID();
    }

    // Open the home page.
    @GetMapping("/")
    String home() {
        return "home";
    }

    // Search inventory details and pickup history using the selected filters.
    @GetMapping("/inventory")
    String inventory(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "") String status,
            @RequestParam(defaultValue = "false") boolean archived,
            HttpServletRequest request,
            Model model) {

        boolean isAdmin = admin(request);
        if (archived && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        // Available means stock remains. Other statuses match past transactions.
        String sql = """
                SELECT l.id, c.name, c.category, l.received_qty, l.remaining,
                       d.received, l.size, l.color, l.brand
                FROM donation_line l
                JOIN catalog_item c ON c.id = l.catalog_id
                JOIN donation d ON d.id = l.donation_id
                JOIN donor_record r ON r.id = d.donor_id
                WHERE l.archived = ?
                  AND (? = '' OR c.category = ?)
                  AND (
                    ? = ''
                    OR (? = 'Available' AND l.remaining > 0)
                    OR EXISTS (
                      SELECT 1 FROM outgoing o
                      WHERE o.line_id = l.id AND o.action = ?
                    )
                  )
                  AND (
                    strpos(lower(concat_ws(' ', l.id, c.name, c.category,
                        l.received_qty, l.remaining, d.received, l.size, l.gender,
                        l.color, l.brand, l.condition_note, l.notes, l.recorded_by,
                        CASE WHEN l.remaining > 0 THEN 'Available' END,
                        CASE WHEN ? THEN concat_ws(' ', r.display_name,
                            l.recorded_value, l.value_basis) END)), lower(?)) > 0
                    OR EXISTS (
                      SELECT 1 FROM outgoing o
                      LEFT JOIN partner_school school ON school.id = o.school_id
                      WHERE o.line_id = l.id
                        AND strpos(lower(concat_ws(' ', o.action, o.qty,
                            o.event_date, school.name, o.destination,
                            o.notes, o.recorded_by)), lower(?)) > 0
                    )
                  )
                ORDER BY l.id DESC
                """;

        q = q.strip();
        model.addAttribute("items", db.queryForList(
                sql, archived, category, category, status, status, status, isAdmin, q, q));
        model.addAttribute("q", q);
        model.addAttribute("categoryFilter", category);
        model.addAttribute("statusFilter", status);
        model.addAttribute("categories", categories());
        model.addAttribute("archived", archived);
        return "inventory";
    }

    // Let admins search the original spreadsheet records.
    @GetMapping("/legacy")
    String legacy(@RequestParam(defaultValue = "") String q, Model model) {
        model.addAttribute("q", q);
        model.addAttribute("rows", db.queryForList("""
                SELECT * FROM inventory
                WHERE strpos(lower(concat_ws(' ', item_id, item_name, quantity,
                    size, gender, color, brand, date_received, donor, acknowledged,
                    status, estimated_value, school, notes)), lower(?)) > 0
                ORDER BY item_id
                """, q.strip()));
        return "legacy";
    }

    // Load catalog choices. Only admins receive the suggested dollar values.
    private void catalog(Model model, boolean isAdmin) {
        model.addAttribute("categories", categories());
        model.addAttribute("catalog", db.queryForList(
                "SELECT id,category,name,size_group,"
                + (isAdmin ? "suggested_unit_value" : "NULL AS suggested_unit_value")
                + " FROM catalog_item ORDER BY category,name"));
    }

    // Fill the intake form and its dropdowns.
    @GetMapping("/inventory/add")
    String intake(@RequestParam(required = false) Long donationId,
                  Model model, HttpServletRequest request) {
        catalog(model, admin(request));
        model.addAttribute("donors", db.queryForList(
                "SELECT id,display_name FROM donor_record ORDER BY display_name,id"));

        if (donationId != null) {
            model.addAttribute("donation", one("SELECT * FROM donation WHERE id=?", donationId));
        }

        model.addAttribute("genders", GENDERS);
        model.addAttribute("colors", COLORS);
        model.addAttribute("numeric", NUMERIC);
        model.addAttribute("clothing", CLOTHING);
        model.addAttribute("today", LocalDate.now());
        return "add-item";
    }

    // These names match the fields on the intake and edit form.
    public record Intake(
            Long donationId, Long donorId, LocalDate received,
            String category, Long catalogId, Integer quantity,
            String size, String gender, String color, String brand,
            String conditionNote, BigDecimal value, String basis,
            String notes, UUID submission) {}

    // Save an item under a new or existing donation receipt.
    @PostMapping("/inventory/add")
    @Transactional
    String saveIntake(@ModelAttribute Intake f, HttpServletRequest request, Principal user) {
        require(f.submission() != null, "Reload the form before saving.");
        var item = validateLine(f);
        require(f.value() == null || admin(request), "Only administrators may enter a value.");

        BigDecimal value = f.value();
        String basis = f.basis();
        if (value == null) {
            value = (BigDecimal) item.get("suggested_unit_value");
            basis = value == null ? null : "Unit";
        }
        money(value);
        require(value == null || "Unit".equals(basis) || "Whole line".equals(basis),
                "Choose a value basis.");

        Long donationId = f.donationId();
        if (donationId == null) {
            require(f.received() != null && !f.received().isAfter(LocalDate.now()),
                    "Select a receipt date up to today.");
            one("SELECT id FROM donor_record WHERE id=?", f.donorId());
            donationId = db.queryForObject(
                    "INSERT INTO donation(donor_id,received) VALUES (?,?) RETURNING id",
                    Long.class, f.donorId(), f.received());
        } else {
            one("SELECT id FROM donation WHERE id=?", donationId);
        }

        // All units are available when the item is first received.
        Long line = db.queryForObject("""
                INSERT INTO donation_line(
                    donation_id,catalog_id,received_qty,remaining,size,gender,color,
                    brand,condition_note,recorded_value,value_basis,notes,recorded_by,submission)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """, Long.class, donationId, f.catalogId(), f.quantity(), f.quantity(),
                clean(f.size(), 50), clean(f.gender(), 50), clean(f.color(), 50),
                clean(f.brand(), 100), clean(f.conditionNote(), 100), value, basis,
                clean(f.notes(), 4000), user.getName(), f.submission());

        return "redirect:/inventory/" + line;
    }

    // Use the same quantity and dropdown checks for intake and editing.
    private Map<String, Object> validateLine(Intake f) {
        require(f.quantity() != null && f.quantity() > 0, "Enter a positive quantity.");
        var item = one("SELECT * FROM catalog_item WHERE id=? AND category=?",
                f.catalogId(), f.category());

        String size = clean(f.size(), 50);
        String gender = clean(f.gender(), 50);
        String color = clean(f.color(), 50);
        String group = (String) item.get("size_group");

        require(size == null || size.equals("N/A")
                        || (!group.equals("Clothing") && NUMERIC.contains(size))
                        || (!group.equals("Numeric") && CLOTHING.contains(size)),
                "Select a size for this item.");
        require(gender == null || GENDERS.contains(gender), "Select a listed gender.");
        require(color == null || COLORS.contains(color), "Select a listed color.");
        return item;
    }

    // Open an active item with its current details filled in.
    @GetMapping("/setup/items/{id}/edit")
    String editItem(@PathVariable long id, Model model, HttpServletRequest request) {
        var line = one("""
                SELECT l.*, c.category
                FROM donation_line l JOIN catalog_item c ON c.id=l.catalog_id
                WHERE l.id=? AND NOT l.archived
                """, id);
        model.addAttribute("editing", line);
        return intake(((Number) line.get("donation_id")).longValue(), model, request);
    }

    // Save corrections while keeping the units already given out.
    @PostMapping("/setup/items/{id}/edit")
    @Transactional
    String saveEdit(@PathVariable long id, @ModelAttribute Intake f,
                    @RequestParam long revision) {
        validateLine(f);
        money(f.value());
        String basis = f.value() == null ? null : f.basis();
        require(f.value() == null || "Unit".equals(basis) || "Whole line".equals(basis),
                "Choose a value basis.");

        // received_qty - remaining is the number of units that already went out.
        int changed = db.update("""
                UPDATE donation_line
                SET catalog_id=?, remaining=?-(received_qty-remaining),
                    received_qty=?, size=?, gender=?, color=?, brand=?,
                    condition_note=?, notes=?, recorded_value=?, value_basis=?,
                    revision=revision+1
                WHERE id=? AND revision=? AND NOT archived
                  AND ?>=received_qty-remaining
                """, f.catalogId(), f.quantity(), f.quantity(), clean(f.size(), 50),
                clean(f.gender(), 50), clean(f.color(), 50), clean(f.brand(), 100),
                clean(f.conditionNote(), 100), clean(f.notes(), 4000),
                f.value(), basis, id, revision, f.quantity());

        require(changed == 1,
                "Reload the item and check that the quantity covers all past pickups.");
        return "redirect:/inventory/" + id;
    }

    // Archive or restore an item without deleting its history.
    @PostMapping("/setup/items/{id}/archive")
    String archive(@PathVariable long id, @RequestParam boolean archived,
                   @RequestParam long revision) {
        int changed = db.update("""
                UPDATE donation_line SET archived=?, revision=revision+1
                WHERE id=? AND revision=?
                """, archived, id, revision);
        require(changed == 1, "This item changed. Reload it before trying again.");
        return "redirect:/inventory/" + id;
    }

    // Show one item, its current balance, and every recorded pickup.
    @GetMapping("/inventory/{id:[0-9]+}")
    String detail(@PathVariable long id, Model model, HttpServletRequest request) {
        model.addAttribute("line", one("""
                SELECT l.*, c.name,c.category,d.received,r.display_name
                FROM donation_line l
                JOIN donation d ON d.id=l.donation_id
                JOIN donor_record r ON r.id=d.donor_id
                JOIN catalog_item c ON c.id=l.catalog_id
                WHERE l.id=? AND (NOT l.archived OR ?)
                """, id, admin(request)));

        model.addAttribute("history", db.queryForList("""
                SELECT o.*,s.name AS school
                FROM outgoing o LEFT JOIN partner_school s ON s.id=o.school_id
                WHERE line_id=? ORDER BY event_date,id
                """, id));
        model.addAttribute("schools", db.queryForList(
                "SELECT * FROM partner_school ORDER BY name"));
        model.addAttribute("today", LocalDate.now());
        return "detail";
    }

    // Correct the shared receipt date for all items in a donation.
    @PostMapping("/setup/receipt-date/{id}")
    @Transactional
    String correctReceiptDate(@PathVariable long id, @RequestParam LocalDate received) {
        require(!received.isAfter(LocalDate.now()), "Choose today or an earlier receipt date.");

        var donation = one("""
                SELECT d.id FROM donation d JOIN donation_line l ON l.donation_id=d.id
                WHERE l.id=? FOR UPDATE OF d
                """, id);

        var earliest = db.queryForObject("""
                SELECT min(o.event_date) FROM outgoing o JOIN donation_line l ON l.id=o.line_id
                WHERE l.donation_id=?
                """, LocalDate.class, donation.get("id"));

        require(earliest == null || !received.isAfter(earliest),
                "The receipt date must be on or before the first outgoing transaction.");
        db.update("UPDATE donation SET received=? WHERE id=?", received, donation.get("id"));
        return "redirect:/inventory/" + id;
    }

    // One movement records one outgoing quantity and its destination.
    public record Movement(
            Integer quantity, String action, LocalDate date, Long schoolId,
            String destination, String notes, UUID submission) {}

    // Record a pickup or discard and subtract its quantity from stock.
    @PostMapping("/inventory/{id}/outgoing")
    @Transactional
    String move(@PathVariable long id, @ModelAttribute Movement f,
                HttpServletRequest request, Principal user) {
        require(f.submission() != null, "Reload the form before saving.");
        require(f.quantity() != null && f.quantity() > 0, "Enter a positive outgoing quantity.");
        require(f.action() != null
                        && List.of("Distributed", "Donated", "Discarded").contains(f.action()),
                "Choose an outgoing action.");

        if (!"Distributed".equals(f.action()) && !admin(request)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access required.");
        }

        var donation = one("""
                SELECT d.received FROM donation d JOIN donation_line l ON l.donation_id=d.id
                WHERE l.id=? FOR SHARE OF d
                """, id);
        var received = ((java.sql.Date) donation.get("received")).toLocalDate();
        require(f.date() != null && !f.date().isBefore(received)
                        && !f.date().isAfter(LocalDate.now()),
                "Choose a date between intake and today.");

    Long school = null;
    String destination = null;
    if (!"Discarded".equals(f.action())) {
      // Zero is the form's "Other destination" option.
      if (f.schoolId() != null && f.schoolId() != 0L) {
        one("SELECT id FROM partner_school WHERE id = ?", f.schoolId());
        school = f.schoolId();
      } else {
        destination = clean(f.destination(), 250);
        require(destination != null, "Select a school or enter another destination.");
      }
    }

        int changed = db.update("""
                UPDATE donation_line SET remaining=remaining-?, revision=revision+1
                WHERE id=? AND NOT archived AND remaining>=?
                """, f.quantity(), id, f.quantity());
        require(changed == 1, "Check the current balance and whether the item was archived.");

        db.update("""
                INSERT INTO outgoing(
                    line_id,action,qty,event_date,school_id,destination,notes,recorded_by,submission)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, id, f.action(), f.quantity(), f.date(), school, destination,
                clean(f.notes(), 4000), user.getName(), f.submission());
        return "redirect:/inventory/" + id;
    }

    // Load the lists admins maintain.
    @GetMapping("/setup")
    String setup(Model model) {
        catalog(model, true);
        model.addAttribute("schools", db.queryForList(
                "SELECT name FROM partner_school ORDER BY name"));
        model.addAttribute("donors", db.queryForList(
                "SELECT display_name FROM donor_record ORDER BY display_name"));
        return "setup";
    }

    // Save an individual donor or an organization.
    @PostMapping("/setup/donor")
    String donor(@RequestParam String kind,
                 @RequestParam(defaultValue = "") String firstName,
                 @RequestParam(defaultValue = "") String lastName,
                 @RequestParam(defaultValue = "") String organization) {
        var first = clean(firstName, 100);
        var last = clean(lastName, 100);
        var org = clean(organization, 200);
        boolean individual = "Individual".equals(kind);

        require(individual ? first != null && last != null
                        : "Organization".equals(kind) && org != null,
                "Enter the donor's required name fields.");

        db.update("INSERT INTO donor_record(kind,first_name,last_name,organization) VALUES (?,?,?,?)",
                kind, individual ? first : null, individual ? last : null, individual ? null : org);
        return "redirect:/setup";
    }

    // Add a school to the outgoing form's dropdown.
    @PostMapping("/setup/school")
    String school(@RequestParam String name) {
        var label = clean(name, 150);
        require(label != null, "Enter a school name.");
        db.update("INSERT INTO partner_school(name) VALUES (?)", label);
        return "redirect:/setup";
    }

    // Add an item choice and pick which sizes it supports.
    // All category dropdowns use the same saved list.
  private List<String> categories() {
    return db.queryForList("SELECT name FROM inventory_category ORDER BY id", String.class);
  }

  @PostMapping("/setup/category")
  String addCategory(@RequestParam String name) {
    var label = clean(name, 100);
    require(label != null, "Enter a category name.");
    db.update("INSERT INTO inventory_category(name) VALUES (?)", label);
    return "redirect:/setup#item-catalog";
  }

  @PostMapping("/setup/catalog")
    String addType(@RequestParam String category, @RequestParam String name,
                   @RequestParam String sizeGroup) {
        var label = clean(name, 150);
        require(label != null && categories().contains(category)
                        && List.of("Numeric", "Clothing", "General").contains(sizeGroup),
                "Choose a category, item name and size group.");
        db.update("INSERT INTO catalog_item(category,name,size_group) VALUES (?,?,?)",
                category, label, sizeGroup);
        return "redirect:/setup";
    }

    // Set the suggested unit value used for future receipts.
    @PostMapping("/setup/value")
    String rate(@RequestParam long catalogId, @RequestParam(required = false) BigDecimal unitValue) {
        money(unitValue);
        require(db.update("UPDATE catalog_item SET suggested_unit_value=? WHERE id=?",
                        unitValue, catalogId) == 1, "Select a listed item.");
        return "redirect:/setup";
    }

    // Summarize donations and school pickups for a date range.
    @GetMapping("/reports")
    String reports(@RequestParam(required = false) LocalDate from,
                   @RequestParam(required = false) LocalDate through, Model model) {
        if (from == null) from = LocalDate.now().withDayOfYear(1);
        if (through == null) through = LocalDate.now();
        require(!from.isAfter(through), "Start date must precede the end date.");

        model.addAttribute("from", from);
        model.addAttribute("through", through);
        model.addAttribute("donors", db.queryForList("""
                SELECT r.id,r.display_name,count(DISTINCT d.id) AS gifts,
                       sum(l.received_qty) AS units,
                       sum(CASE WHEN value_basis='Unit' THEN recorded_value*received_qty
                                ELSE recorded_value END) AS known_value,
                       count(*) FILTER (WHERE recorded_value IS NULL) AS unvalued
                FROM donor_record r JOIN donation d ON r.id=d.donor_id
                JOIN donation_line l ON d.id=l.donation_id
                WHERE d.received BETWEEN ? AND ?
                GROUP BY r.id ORDER BY r.display_name,r.id
                """, from, through));

        model.addAttribute("schools", db.queryForList("""
                SELECT s.name,c.name AS item,sum(o.qty) AS units
                FROM outgoing o JOIN partner_school s ON s.id=o.school_id
                JOIN donation_line l ON l.id=o.line_id
                JOIN catalog_item c ON c.id=l.catalog_id
                WHERE o.event_date BETWEEN ? AND ?
                GROUP BY s.id,c.id ORDER BY s.name,c.name
                """, from, through));
        return "reports";
    }

    // Explain when a record or form was already saved.
    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    String duplicate(Model model) {
        model.addAttribute("message",
                "This entry already exists or this form was already saved. Check the existing records.");
        return "problem";
    }

    // Display the error message on the project's error page.
    @ExceptionHandler(ResponseStatusException.class)
    String problem(ResponseStatusException error, HttpServletResponse response, Model model) {
        response.setStatus(error.getStatusCode().value());
        model.addAttribute("message", error.getReason());
        return "problem";
    }
}