// Keeps the dropdowns and required fields in sync with the user's choices.

// Hide unused fields and keep them out of the submitted form.
function showField(id, visible) {
    const label = document.getElementById(id);
    const field = label.querySelector('input,select');
    label.hidden = !visible;
    field.disabled = !visible;
    field.required = visible;
}

const category = document.getElementById('category');
if (category) {
    const catalog = document.getElementById('catalog');
    const size = document.getElementById('size');

    // Show the sizes that fit the selected item.
    function filterSizes(reset = true) {
        const item = catalog.selectedOptions[0];

        for (const group of size.querySelectorAll('optgroup')) {
            group.disabled = item.dataset.group !== 'General'
                && group.dataset.group !== item.dataset.group;
            group.hidden = group.disabled;
        }

        if (reset) size.value = '';

        const hint = document.getElementById('rateHint');
        if (hint) {
            hint.textContent = item.dataset.rate
                ? 'Leaving the amount blank uses $' + item.dataset.rate + ' per unit.'
                : 'No reference value configured. Leave blank if unknown.';
        }
    }

    // Show the items that belong to the chosen category.
    function filterItems(reset = true) {
        for (const option of catalog.options) {
            option.disabled = !!option.value && option.dataset.category !== category.value;
            option.hidden = option.disabled;
        }

        if (reset) catalog.value = '';
        filterSizes(reset);
    }

    category.addEventListener('change', () => filterItems());
    catalog.addEventListener('change', () => filterSizes());
    filterItems(false); // Keep saved choices when opening an edit.
}

const action = document.getElementById('action');
if (action) {
    const school = document.querySelector('#schoolLabel select');

    function destinationFields() {
        const needsRecipient = action.value === 'Distributed' || action.value === 'Donated';
        showField('schoolLabel', needsRecipient);
        showField('destinationLabel', needsRecipient && school.value === '0');
    }

    action.addEventListener('change', destinationFields);
    school.addEventListener('change', destinationFields);
    destinationFields();
}

const kind = document.getElementById('kind');
if (kind) {
    // Ask for the name fields that match the donor type.
    function donorFields() {
        showField('firstLabel', kind.value === 'Individual');
        showField('lastLabel', kind.value === 'Individual');
        showField('orgLabel', kind.value === 'Organization');
    }

    kind.addEventListener('change', donorFields);
    donorFields();
}

document.getElementById('print')?.addEventListener('click', () => window.print());
document.getElementById('back')?.addEventListener('click', () => history.back());