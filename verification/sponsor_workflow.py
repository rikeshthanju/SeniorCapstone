"""Test the inventory workflow using fictional records in a local test database."""

import os
import re
import sys
import uuid
from datetime import date
from decimal import Decimal
from html import unescape
from html.parser import HTMLParser
from http.cookiejar import CookieJar
from urllib.error import HTTPError
from urllib.parse import urlencode, urlparse
from urllib.request import HTTPCookieProcessor, build_opener


BASE = os.environ.get("SPARK_TEST_URL", "http://localhost:8080").rstrip("/")

if urlparse(BASE).hostname not in {"localhost", "127.0.0.1"}:
    sys.exit("Run this test against a local test database.")

if "--write-demo-data" not in sys.argv:
    sys.exit("Add --write-demo-data to allow this test to create fictional records.")


class Fields(HTMLParser):
    """Read the hidden values needed to submit a form."""

    def __init__(self, page):
        super().__init__()
        self.inputs = {}
        self.feed(page)

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "input" and "name" in attrs:
            self.inputs[attrs["name"]] = attrs.get("value", "")


class Browser:
    """Keep a separate login session for each test user."""

    def __init__(self, username):
        self.client = build_opener(HTTPCookieProcessor(CookieJar()))
        password = os.environ[f"SPARK_{username.upper()}_PASSWORD"]
        path, _ = self.post("/login", "/login", username=username, password=password)
        if path == "/login":
            raise AssertionError(f"Login failed for {username}. Check the test password.")

    def page(self, path):
        with self.client.open(BASE + path) as response:
            return response.read().decode()

    def post(self, origin, path, **fields):
        inputs = Fields(self.page(origin)).inputs
        data = {
            key: inputs[key]
            for key in ("_csrf", "submission")
            if key in inputs
        }
        data.update(fields)

        with self.client.open(BASE + path, urlencode(data).encode()) as response:
            return urlparse(response.url).path, response.read().decode()


class ReportRows(HTMLParser):
    """Read the text in each table cell, including text inside links or spans."""

    def __init__(self, page):
        super().__init__()
        self.rows = []
        self.row = None
        self.cell = None
        self.feed(page)
        self.close()

    def handle_starttag(self, tag, attrs):
        if tag == "tr":
            self.row = []
        elif tag == "td" and self.row is not None:
            self.cell = []

    def handle_data(self, text):
        if self.cell is not None:
            self.cell.append(text)

    def handle_endtag(self, tag):
        if tag == "td" and self.cell is not None:
            self.row.append("".join(self.cell).strip())
            self.cell = None
        elif tag == "tr" and self.row is not None:
            if self.row:
                self.rows.append(self.row)
            self.row = None


def expect_status(status, operation):
    """Check that the app rejects an action with the expected status."""
    try:
        operation()
    except HTTPError as error:
        assert error.code == status, f"Expected HTTP {status}, got {error.code}"
        return
    raise AssertionError(f"Expected HTTP {status}, but the action succeeded.")


def option_id(page, label):
    """Find a dropdown ID using the name shown on the form."""
    options = re.findall(
        r'<option[^>]*value="(\d+)"[^>]*>([^<]*)</option>', page
    )
    for value, text in options:
        if unescape(text).strip() == label:
            return value
    raise AssertionError(f"Dropdown option missing: {label}")


def report_value(page, donor_name, expected_units, receipt_path, report_path):
    """Check this donor's receipt and units, then return the known dollar value."""
    for row in ReportRows(page).rows:
        if len(row) < 4 or row[0] != donor_name:
            continue

        assert row[1:3] == ["1", str(expected_units)], (
            f"{donor_name}: expected 1 donation and {expected_units} units, "
            f"but the report shows {row[1]} donation(s) and {row[2]} units. "
            f"Check {BASE}{receipt_path} and {BASE}{report_path}."
        )
        amount = row[3].replace("$", "").replace(",", "").strip()
        return Decimal(amount or "0")

    raise AssertionError(
        f"Donor {donor_name} is missing after saving {BASE}{receipt_path}. "
        f"Open {BASE}{report_path} as admin and check the Donations by donor table."
    )


# Give each run its own donor so earlier runs cannot affect the totals.
admin = Browser("admin")
volunteer = Browser("volunteer")
name = "QA " + uuid.uuid4().hex[:10]
today = date.today().isoformat()
report_path = "/reports?" + urlencode({"from": today, "through": today})

admin.post("/setup", "/setup/donor", kind="Organization", organization=name)
add_page = admin.page("/inventory/add")
donor_id = option_id(add_page, name)
basketball_id = option_id(add_page, "Basketball")

# Receive the basketballs before looking for the donor in the report.
path, detail = volunteer.post(
    "/inventory/add",
    "/inventory/add",
    donorId=donor_id,
    received=today,
    category="Sports",
    catalogId=basketball_id,
    quantity=10,
)
assert re.fullmatch(r"/inventory/\d+", path), (
    f"Expected a saved basketball record, but the app returned {path}."
)

before_value = report_value(admin.page(report_path), name, 10, path, report_path)
print(f"PASS: {name} has 1 donation and 10 units. Starting value: ${before_value:.2f}")

school_a = option_id(detail, "John Rolfe")
school_b = option_id(detail, "Brookland")
outgoing_path = path + "/outgoing"


def move(user, quantity, action, **destination):
    """Record items leaving the basketball inventory."""
    return user.post(
        path, outgoing_path, quantity=quantity, date=today, action=action, **destination
    )


expect_status(403, lambda: volunteer.page("/setup"))
expect_status(403, lambda: volunteer.page("/reports"))
expect_status(403, lambda: move(volunteer, 1, "Discarded"))
expect_status(400, lambda: move(admin, 3, "Donated"))

# Split the 10 basketballs and check the balance after each pickup.
for user, quantity, action, destination, remaining in [
    (admin, 3, "Donated", {"destination": "QA community center"}, 7),
    (volunteer, 5, "Distributed", {"schoolId": school_a}, 2),
    (volunteer, 2, "Distributed", {"schoolId": school_b}, 0),
]:
    _, detail = move(user, quantity, action, **destination)
    assert f"<strong>{remaining}</strong> available" in detail
    if remaining == 2:
        expect_status(400, lambda: move(volunteer, 3, "Distributed", schoolId=school_b))

assert all(label in detail for label in ["QA community center", "John Rolfe", "Brookland"])
assert "Basketball" in admin.page("/inventory")
assert "Original inventory records" in admin.page("/legacy")
expect_status(403, lambda: volunteer.page("/legacy"))

expect_status(
    400,
    lambda: admin.post("/setup", "/setup/donor", kind="Individual", firstName="Test"),
)
admin.post("/setup", "/setup/donor", kind="Individual", firstName="Test", lastName=name)
admin.post("/setup", "/setup/school", name=name)

# Add two instruments worth $7.50 each to the same donation.
instrument = name + " instrument"
admin.post("/setup", "/setup/catalog", category="Music", name=instrument, sizeGroup="General")
instrument_id = option_id(admin.page("/inventory/add"), instrument)
admin.post("/setup", "/setup/value", catalogId=instrument_id, unitValue="7.50")

donation_link = re.search(r"/inventory/add\?donationId=(\d+)", detail)
assert donation_link, "The basketball detail page is missing the add-to-donation link."

second_path, second = volunteer.post(
    "/inventory/add",
    "/inventory/add",
    donationId=donation_link.group(1),
    category="Music",
    catalogId=instrument_id,
    quantity=2,
)
assert re.fullmatch(r"/inventory/\d+", second_path), (
    f"Expected a saved instrument record, but the app returned {second_path}."
)
assert second_path != path, "The instruments should have their own inventory record."
assert "Recorded value:" not in second

after_value = report_value(admin.page(report_path), name, 12, second_path, report_path)
expected_value = before_value + Decimal("15.00")
assert after_value == expected_value, (
    f"{name}: starting value=${before_value:.2f}, expected=${expected_value:.2f}, "
    f"actual=${after_value:.2f}. Check the instrument record at {BASE}{second_path}."
)
print("PASS: split quantities, donor report, and $15 value increase.")

# Edit the receipt while keeping the history of all 10 outgoing items.
record_id = path.rsplit("/", 1)[1]
edit_url = f"/setup/items/{record_id}/edit"
archive_url = f"/setup/items/{record_id}/archive"
row_link = f'href="{path}"'
revision = Fields(admin.page(edit_url)).inputs["revision"]

edit_fields = {
    "category": "Sports",
    "catalogId": basketball_id,
    "revision": revision,
    "brand": name + " brand",
    "quantity": 12,
    "notes": "Inventory edit check",
}

expect_status(403, lambda: volunteer.page(edit_url))
expect_status(400, lambda: admin.post(edit_url, edit_url, **dict(edit_fields, quantity=9)))
_, corrected = admin.post(edit_url, edit_url, **edit_fields)
assert "<strong>2</strong> available" in corrected

# An old copy of the form should not overwrite a newer edit.
expect_status(400, lambda: admin.post(edit_url, edit_url, **edit_fields))


def matches(user, **filters):
    """Check whether the basketball record appears in the search results."""
    return row_link in user.page("/inventory?" + urlencode(filters))


assert matches(admin, q=name + " brand", category="Sports", status="Distributed")
assert matches(admin, q="John Rolfe", status="Available")
assert matches(admin, q="Brookland", status="Distributed")
assert matches(admin, q="Inventory edit check")
assert matches(admin, q=name, category="Sports")
assert not matches(admin, q=name + " brand", category="Music")
assert not matches(admin, q="no such inventory record")

instrument_link = f'href="{second_path}"'
assert instrument_link in admin.page("/inventory?" + urlencode({"q": "7.50"}))
assert instrument_link not in volunteer.page("/inventory?" + urlencode({"q": "7.50"}))


# Archive the record, check its history, then restore it.
expect_status(400, lambda: move(admin, 1, "Donated", schoolId=0, destination=" "))
expect_status(400, lambda: move(volunteer, 1, "Distributed", schoolId=0))

_, school_receipt = move(admin, 1, "Donated", schoolId=school_a)
assert "<strong>1</strong> available" in school_receipt

_, other_receipt = move(volunteer, 1, "Distributed", schoolId=0, destination="QA arts center")
assert "QA arts center" in other_receipt
assert "<strong>0</strong> available" in other_receipt

revision = Fields(admin.page(path)).inputs["revision"]
expect_status(
    403,
    lambda: volunteer.post(path, archive_url, archived="true", revision=revision),
)
_, archived = admin.post(path, archive_url, archived="true", revision=revision)

assert not matches(admin, q=name + " brand")
assert matches(admin, q=name + " brand", archived="true")
assert "John Rolfe" in archived and "Save transaction" not in archived
expect_status(404, lambda: volunteer.page(path))
expect_status(403, lambda: volunteer.page("/inventory?archived=true"))
expect_status(400, lambda: move(admin, 1, "Discarded"))

revision = Fields(archived).inputs["revision"]
admin.post(path, archive_url, archived="false", revision=revision)
assert matches(admin, q=name + " brand")

print("PASS: edits, search, filters, archive, restore, and permissions.")