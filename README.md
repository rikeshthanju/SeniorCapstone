# Start 1 Spark sponsor prototype

Start 1 Spark uses this inventory system to record donated items, track where they go, and see how many remain. One donation can contain several types of items, and items from the same donation can go to different schools on different dates.

The prototype uses Java 21, Spring Boot, Thymeleaf, Gradle, and PostgreSQL.

## 1. Check your project

Open the folder containing `gradlew.bat` in VS Code. Choose **Terminal → New Terminal** and select PowerShell.

```powershell
git status --short --branch
java -version
```

Use Java 21. The original sponsor work was developed on `feature/sponsor-inventory`, based on `feature/inventory-system`. The branch for publishing this update is `feature/inventory-sponsor-updates`.

## 2. Create a separate demo database

1. Open pgAdmin and connect to your local PostgreSQL server.
2. Right-click **Databases → Create → Database**.
3. Enter `start1spark_sponsor_demo` and click **Save**. If you already use this demo database, keep using it.

When the application or its startup test first connects, Flyway runs the migrations in `src/main/resources/db/migration`. These create the prototype tables and starter lists. Skip the older `database/schema.sql` and `database/sample-data.sql` scripts for this demo.

Use fictional records. The automated test adds records to whichever database the running website uses.

## 3. Set the passwords and build

Run these commands from the project root. The credential prompts hide what you type.

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/start1spark_sponsor_demo'

$dbLogin = Get-Credential -UserName 'postgres' -Message 'Enter your local PostgreSQL password'
$env:DB_USER = $dbLogin.UserName
$env:DB_PASSWORD = $dbLogin.GetNetworkCredential().Password

$adminLogin = Get-Credential -UserName 'admin' -Message 'Choose the website admin password'
$env:SPARK_ADMIN_PASSWORD = $adminLogin.GetNetworkCredential().Password

$volunteerLogin = Get-Credential -UserName 'volunteer' -Message 'Choose the website volunteer password'
$env:SPARK_VOLUNTEER_PASSWORD = $volunteerLogin.GetNetworkCredential().Password

.\gradlew.bat clean test bootJar
```

Use your existing PostgreSQL password for the database prompt. Choose two different, nonempty passwords for the website accounts. Wait for `BUILD SUCCESSFUL`. The first build may take longer while Gradle downloads dependencies.

## 4. Run the website

In the **same PowerShell window**, run:

```powershell
.\gradlew.bat bootRun
```

Wait for `Started InventoryApplication`, then open <http://localhost:8080>. Sign in as `admin` using the website admin password.

Keep this terminal running while you use the site. Press **Ctrl+C** to stop it. If you open a new terminal later, set the environment variables again.

## 5. Walk through the sponsor example

### Prepare the lists and receive 10 basketballs

1. As admin, open **Manage Lists**. Add a fictional individual donor with a first and last name. Use a fresh name so you can recognize the donation in Reports.
2. Check the five starting schools: **John Rolfe, Brookland, Falling Creek, Salem Church, and Lucille Brown**. You can add another school here. Names can be up to 150 characters, and saved schools appear in the outgoing form.
3. To demonstrate a new category, use **Add category** directly above **Item catalog**. For example, add `STEM`, then add `Robot kit` under STEM with the `General` size group. If those entries already exist, reuse them. The category is available in intake, editing, and inventory filters.
4. Under **Reference values**, set **Basketball** to `10.00` per unit for this fictional example.
5. Open **Receive items**. Choose the donor, today’s date, **Sports → Basketball**, and quantity **10**. Leave the dollar amount blank so the saved reference value applies. Save and confirm **10 received, 10 available**.

### Send the basketballs to three recipients

| Action | What to enter | Expected balance |
| --- | --- | --- |
| Donated | As admin, select **Falling Creek**, quantity **3**, and today’s date. A listed school is enough. To demonstrate the alternative, briefly select **Other destination** to show the place-name field, then switch back to Falling Creek before saving. | 7 |
| Distributed | Sign in as `volunteer`, open the same record, and send **5** to **John Rolfe**. | 2 |
| Check the limit | Try sending **3** more. The app should reject the request and keep the balance at **2**. | 2 |
| Distributed | Send the final **2** to **Brookland**. | 0 |

Refresh the detail page. All three saved transactions should show their dates, quantities, and recipients. **Donated** and **Distributed** both accept a listed school or an **Other destination** with a place name. Transaction notes are optional. **Discarded** has no recipient.

### Check reports, search, and corrections

1. While signed in as `volunteer`, open <http://localhost:8080/reports>. Expect a **403 access-denied** response.
2. Sign back in as `admin` and open **Reports**. Select dates that include today. Before making any edits, the fictional donor should show **1 donation, 10 units received, and $100 known value**. The item history shows the exact 3/5/2 split. School report totals may also include earlier demo transactions from the same day. Use **Print / Save PDF** to open the print dialog.
3. Open **Inventory** and search for `Brookland`. Apply **Sports** and **Distributed** to find the basketball record using its earlier pickup history.
4. Edit the original received quantity from **10 to 12**. The record should show **2 available**, and the three outgoing entries should still be there.
5. Archive the record. Confirm it disappears from active inventory, then find it in **Archived**, open its history, and restore it.
6. To test a gift containing several item types, open the item history and choose **Add another item to this donation**. Add a different item. The donor’s unit count should increase while the donation count stays at **1**.

## 6. Run the automated workflow test

Keep the website running against the demo database. Open a **second PowerShell terminal** in the same project folder. Enter the same website passwords you used in step 3.

```powershell
$adminLogin = Get-Credential -UserName 'admin' -Message 'Enter the website admin password'
$env:SPARK_ADMIN_PASSWORD = $adminLogin.GetNetworkCredential().Password

$volunteerLogin = Get-Credential -UserName 'volunteer' -Message 'Enter the website volunteer password'
$env:SPARK_VOLUNTEER_PASSWORD = $volunteerLogin.GetNetworkCredential().Password

py -3 .\verification\sponsor_workflow.py --write-demo-data
```

If your Python 3 command is `python`, use:

```powershell
python .\verification\sponsor_workflow.py --write-demo-data
```

A successful run prints `PASS` messages and returns to PowerShell without a traceback. The test covers receiving inventory, partial distributions, donor totals, role permissions, search, filters, edits, archive, and restore. Each run creates fresh fictional records.

## 7. Review and push the update branch

First check the branch and remote:

```powershell
git status --short --branch
git remote get-url origin
```

If you are still on `feature/sponsor-inventory` and have not created the new branch yet, run:

```powershell
git switch -c feature/inventory-sponsor-updates
```

If you are already on `feature/inventory-sponsor-updates`, continue below. Confirm `origin` points to the team’s SeniorCapstone repository.

```powershell
git add -- README.md build.gradle src verification
git diff --cached --stat
git diff --cached --check
git diff --cached -- README.md src/main/resources/application.properties
git ls-files -- src/main/resources/db/migration
```

Review the README and confirm the configuration uses environment variables for passwords. The migration list for this version includes **V1 through V6**. Press `q` to leave the diff viewer if needed.

When the staged changes look right:

```powershell
git commit -m "Update sponsor inventory workflows and Windows setup guide"
git push -u origin feature/inventory-sponsor-updates
git status --short --branch
```

For a pull request, choose `feature/inventory-sponsor-updates` as the **compare** branch. Use the branch your team intends to merge into as the **base**. If the original sponsor work has already been published to `feature/sponsor-inventory`, choosing it as the base lets the team review just the new changes. To review the full sponsor prototype against the original inventory system, choose `feature/inventory-system`.

## 8. Milestone notes

For the **December 4 presentation** and **December 7 preliminary report**, use the basketball example to show how one receipt connects to three pickups, a running balance, and donor and school reports.

Questions to confirm with Amber:

- When a school receives items, when should staff choose **Donated** and when should they choose **Distributed**? Should reports combine them or show separate totals?
- Should volunteers be allowed to distribute to an unlisted destination? Who should be able to correct quantities or archive an item with stock remaining?
- Who maintains suggested item values, and when should staff enter their own estimate?
- Which workflows are ready for sponsor approval, and which need another revision?

The fall prototype uses two demo role accounts. Named-user administration, additional reports, historical spreadsheet reconciliation, and production hosting remain later milestones.

## Troubleshooting

| Issue | What to do |
| --- | --- |
| The build succeeds, but the website is unavailable | Run `.\gradlew.bat bootRun` and leave that terminal open. |
| PostgreSQL rejects the login during `contextLoads()` | Check `DB_URL`, `DB_USER`, and `DB_PASSWORD` in the PowerShell window running Gradle. The Gradle test opens its own database connection. |
| Spring reports a missing placeholder | Check the missing variable name in `build/test-results/test`. Set it in the same terminal as Gradle. Both website password variables must have distinct, nonempty values. |
| The donor dropdown is empty | Sign in as admin and add a donor under Manage Lists. |
| Add School reports `character varying(15)` | Confirm `V6__school_name_length.sql` is present and Flyway applied it to the database the app uses. V6 brings the database limit up to 150 characters. |
| Port 8080 is occupied | Stop the older app, or set `$env:SERVER_PORT = '8081'` before `bootRun`. Open <http://localhost:8081> and set `$env:SPARK_TEST_URL = 'http://localhost:8081'` in the automated-test terminal. |
| Original records is empty | A fresh demo database starts without historical spreadsheet records. Those appear when working with a database that contains the older data. |