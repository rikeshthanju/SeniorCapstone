-- Match the 150-character limit on the Add School form.
ALTER TABLE partner_school
    ALTER COLUMN name TYPE varchar(150);
