package app.familygem;

import static app.familygem.Global.gc;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.widget.SwitchCompat;

import org.folg.gedcom.model.ChildRef;
import org.folg.gedcom.model.EventFact;
import org.folg.gedcom.model.Family;
import org.folg.gedcom.model.Name;
import org.folg.gedcom.model.ParentFamilyRef;
import org.folg.gedcom.model.Person;
import org.folg.gedcom.model.SpouseFamilyRef;
import org.folg.gedcom.model.SpouseRef;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.familygem.constant.Choice;
import app.familygem.constant.Extra;
import app.familygem.constant.Gender;
import app.familygem.constant.Relation;
import app.familygem.main.MainActivity;
import app.familygem.util.EventUtilKt;
import app.familygem.util.FamilyUtil;
import app.familygem.util.PersonUtil;
import app.familygem.util.PersonUtilKt;
import app.familygem.util.TreeUtil;

public class PersonEditorActivity extends BaseActivity {

    private String personId; // ID of the person we want to edit. If null we have to create a new person.
    private String familyId;
    private Relation relation; // If not null is the relation between the pivot (personId) and the person we have to create
    private Person person; // The person to edit or create
    private EditText givenNameView;
    private EditText surnameView;
    private RadioGroup radioGroup;
    private RadioButton sexMale;
    private RadioButton sexFemale;
    private RadioButton sexUnknown;
    private RadioButton sexHermaphrodite;
    private int lastChecked;
    private RadioGroup religionGroup;
    private RadioButton religionIslam, religionChristianity, religionJudaism, religionOther;
    private Spinner freedomSpinner;
    private SwitchCompat pregnantSwitch;
    private View bondLayout;
    private TextView bondLabel, bondName;
    private Button bondButton;
    private ImageButton bondDelete;
    private String bondId;
    private EditText birthDate;
    private DateEditorLayout birthDateEditor;
    private EditText birthPlace;
    private RadioGroup statusGroup;
    private RadioButton statusLiving, statusDead, statusDisappeared;
    private EditText deathDate;
    private DateEditorLayout deathDateEditor;
    private EditText deathPlace;
    private boolean fromFamilyActivity; // Previous activity was DetailActivity
    private boolean nameFromPieces; // If the given name and surname come from the Given and Surname pieces, they must return there
    private boolean surnameBefore; // The given name comes after the surname, e.g. "/Simpson/ Homer"
    private String nameSuffix; // Last part of the name, not editable here

    private List<String> currentFreedomOptions;
    private String initialFreedomValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContent(getLayoutInflater().inflate(R.layout.person_editor_activity, null));
        Intent intent = getIntent();
        personId = intent.getStringExtra(Extra.PERSON_ID);
        familyId = intent.getStringExtra(Extra.FAMILY_ID);
        relation = (Relation)intent.getSerializableExtra(Extra.RELATION);
        fromFamilyActivity = intent.getBooleanExtra(Extra.FROM_FAMILY, false);
        nameSuffix = "";

        bar.setTitle(R.string.person);

        givenNameView = findViewById(R.id.editor_name);
        surnameView = findViewById(R.id.editor_surname);
        radioGroup = findViewById(R.id.editor_sexGroup);
        sexMale = findViewById(R.id.editor_sex1);
        sexFemale = findViewById(R.id.editor_sex2);
        sexUnknown = findViewById(R.id.editor_sex3);
        birthDate = findViewById(R.id.editor_birthDate);
        birthDateEditor = findViewById(R.id.editor_birthDateEditor);
        birthPlace = findViewById(R.id.editor_birthPlace);
        statusGroup = findViewById(R.id.editor_statusGroup);
        statusLiving = findViewById(R.id.editor_status_living);
        statusDead = findViewById(R.id.editor_status_dead);
        statusDisappeared = findViewById(R.id.editor_status_disappeared);
        deathDate = findViewById(R.id.editor_deathDate);
        deathDateEditor = findViewById(R.id.editor_deathDateEditor);
        deathPlace = findViewById(R.id.editor_deathPlace);

        religionGroup = findViewById(R.id.editor_religionGroup);
        religionIslam = findViewById(R.id.editor_religion_islam);
        religionChristianity = findViewById(R.id.editor_religion_christianity);
        religionJudaism = findViewById(R.id.editor_religion_judaism);
        religionOther = findViewById(R.id.editor_religion_other);
        freedomSpinner = findViewById(R.id.editor_freedomSpinner);
        pregnantSwitch = findViewById(R.id.editor_pregnant);
        sexHermaphrodite = findViewById(R.id.editor_sex4);

        bondLayout = findViewById(R.id.editor_bond);
        bondLabel = findViewById(R.id.editor_bondLabel);
        bondName = findViewById(R.id.editor_bondName);
        bondButton = findViewById(R.id.editor_bondButton);
        bondDelete = findViewById(R.id.editor_bondDelete);

        updateFreedomSpinner();

        freedomSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String selected = currentFreedomOptions.get(position);
                if (selected.equals(getString(R.string.free))) {
                    bondLayout.setVisibility(View.GONE);
                } else {
                    bondLayout.setVisibility(View.VISIBLE);
                    if (selected.equals(getString(R.string.mou3taq)) || selected.equals(getString(R.string.mou3taqa))) {
                        bondLabel.setText(R.string.liberator);
                        bondButton.setText(bondId == null ? getString(R.string.add_liberator) : getString(R.string.modify));
                    } else {
                        bondLabel.setText(R.string.master);
                        bondButton.setText(bondId == null ? getString(R.string.add_master) : getString(R.string.modify));
                    }
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        bondButton.setOnClickListener(v -> {
            Intent pickIntent = new Intent(this, MainActivity.class);
            pickIntent.putExtra(Choice.PERSON, true);
            choosePersonLauncher.launch(pickIntent);
        });

        bondDelete.setOnClickListener(v -> {
            bondId = null;
            bondName.setText("");
            bondDelete.setVisibility(View.GONE);
            String selected = (String) freedomSpinner.getSelectedItem();
            if (selected.equals(getString(R.string.mou3taq)) || selected.equals(getString(R.string.mou3taqa))) {
                bondButton.setText(R.string.add_liberator);
            } else {
                bondButton.setText(R.string.add_master);
            }
        });

        // Forbidden "/" character in name
        InputFilter[] filters = new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            if (source.toString().contains("/")) return source.toString().replaceAll("/", "");
            return null;
        }};
        givenNameView.setFilters(filters);
        surnameView.setFilters(filters);

        // Toggle sex radio buttons
        View.OnClickListener radioClick = radioButton -> {
            if (radioButton.getId() == lastChecked) {
                radioGroup.clearCheck();
            }
        };
        sexMale.setOnClickListener(radioClick);
        sexFemale.setOnClickListener(radioClick);
        sexUnknown.setOnClickListener(radioClick);
        sexHermaphrodite.setOnClickListener(radioClick);
        radioGroup.setOnCheckedChangeListener((group, checked) -> {
            group.post(() -> {
                lastChecked = checked;
                pregnantSwitch.setEnabled(checked == R.id.editor_sex2);
                if (checked != R.id.editor_sex2) pregnantSwitch.setChecked(false);
                updateFreedomSpinner();
            });
        });

        disableDeath();

        statusGroup.setOnCheckedChangeListener((group, checked) -> {
            if (checked == R.id.editor_status_dead) enableDeath();
            else disableDeath();
        });
        deathPlace.setOnEditorActionListener((vista, actionId, keyEvent) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) save();
            return false;
        });

        findViewById(R.id.editor_cancel).setOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        findViewById(R.id.editor_save).setOnClickListener(button -> {
            button.setEnabled(false); // To avoid multiple clicks
            save();
        });

        if (TreeUtil.INSTANCE.isGlobalGedcomOk(this::populateFields)) populateFields();
    }

    private void updateFreedomSpinner() {
        boolean isFemale = sexFemale.isChecked();
        currentFreedomOptions = new ArrayList<>();
        currentFreedomOptions.add(getString(R.string.free));
        if (isFemale) {
            currentFreedomOptions.add(getString(R.string.amat));
            currentFreedomOptions.add(getString(R.string.oum_al_walad));
            currentFreedomOptions.add(getString(R.string.mou3taqa));
        } else {
            currentFreedomOptions.add(getString(R.string.raqeeq));
            currentFreedomOptions.add(getString(R.string.mou3taq));
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, currentFreedomOptions);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        freedomSpinner.setAdapter(adapter);

        // Try to restore previous selection or set initial
        if (initialFreedomValue != null) {
            String valToMatch = initialFreedomValue;
            if (valToMatch.equalsIgnoreCase("Slave")) valToMatch = isFemale ? "Amat" : "Raqeeq";
            if (valToMatch.equalsIgnoreCase("Mou3taq") && isFemale) valToMatch = "Mou3taqa";
            
            int index = -1;
            for (int i = 0; i < currentFreedomOptions.size(); i++) {
                if (currentFreedomOptions.get(i).equalsIgnoreCase(valToMatch)) {
                    index = i;
                    break;
                }
            }
            if (index != -1) freedomSpinner.setSelection(index);
        }
    }

    ActivityResultLauncher<Intent> choosePersonLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    bondId = result.getData().getStringExtra(Extra.RELATIVE_ID);
                    Person master = gc.getPerson(bondId);
                    if (master != null) {
                        bondName.setText(U.properName(master));
                        bondDelete.setVisibility(View.VISIBLE);
                        bondButton.setText(R.string.modify);
                    }
                }
            }
    );

    private void populateFields() {
        if (relation != null) {
            person = new Person();
            Person pivot = gc.getPerson(personId);
            String surname = null;
            if (relation == Relation.SIBLING) {
                surname = U.surname(pivot);
            } else if (relation == Relation.CHILD) {
                if (fromFamilyActivity) {
                    Family fam = gc.getFamily(familyId);
                    if (!fam.getHusbands(gc).isEmpty())
                        surname = U.surname(fam.getHusbands(gc).get(0));
                    else if (!fam.getChildren(gc).isEmpty())
                        surname = U.surname(fam.getChildren(gc).get(0));
                } else {
                    if (Gender.isMale(pivot))
                        surname = U.surname(pivot);
                    else if (familyId != null) {
                        Family fam = gc.getFamily(familyId);
                        if (fam != null && !fam.getHusbands(gc).isEmpty())
                            surname = U.surname(fam.getHusbands(gc).get(0));
                    }
                }
            }
            surnameView.setText(surname);
            religionIslam.setChecked(true);
            initialFreedomValue = "Free";
            updateFreedomSpinner();
            statusLiving.setChecked(true);
        } else if (personId == null) {
            person = new Person();
            religionIslam.setChecked(true);
            initialFreedomValue = "Free";
            updateFreedomSpinner();
            statusLiving.setChecked(true);
        } else {
            person = gc.getPerson(personId);
            if (!person.getNames().isEmpty()) {
                String givenName = "";
                String surname = "";
                Name name = person.getNames().get(0);
                String value = name.getValue();
                if (value != null) {
                    value = value.trim();
                    if (value.indexOf('/') < value.lastIndexOf('/')) {
                        if (value.indexOf('/') > 0) givenName = value.substring(0, value.indexOf('/')).trim();
                        surname = value.substring(value.indexOf('/') + 1, value.lastIndexOf('/')).trim();
                        nameSuffix = value.substring(value.lastIndexOf('/') + 1).trim();
                        if (givenName.isEmpty() && !nameSuffix.isEmpty()) {
                            givenName = nameSuffix;
                            surnameBefore = true;
                        }
                    } else {
                        givenName = value;
                    }
                } else {
                    if (name.getGiven() != null) {
                        givenName = name.getGiven();
                        nameFromPieces = true;
                    }
                    if (name.getSurname() != null) {
                        surname = name.getSurname();
                        nameFromPieces = true;
                    }
                }
                givenNameView.setText(givenName);
                surnameView.setText(surname);
            }
            switch (Gender.getGender(person)) {
                case MALE: sexMale.setChecked(true); break;
                case FEMALE: sexFemale.setChecked(true); break;
                case UNKNOWN: sexUnknown.setChecked(true); break;
                case OTHER:
                    if ("H".equals(PersonUtilKt.getSex(person).getValue())) sexHermaphrodite.setChecked(true);
                    else sexUnknown.setChecked(true);
                    break;
                default: sexUnknown.setChecked(true);
            }
            lastChecked = radioGroup.getCheckedRadioButtonId();

            for (EventFact fact : person.getEventsFacts()) {
                if (fact.getTag().equals("BIRT")) {
                    if (fact.getDate() != null) birthDate.setText(fact.getDate().trim());
                    if (fact.getPlace() != null) birthPlace.setText(fact.getPlace().trim());
                    break;
                }
            }
            for (EventFact fact : person.getEventsFacts()) {
                if (fact.getTag().equals("DEAT")) {
                    statusDead.setChecked(true);
                    enableDeath();
                    if (fact.getDate() != null) deathDate.setText(fact.getDate().trim());
                    if (fact.getPlace() != null) deathPlace.setText(fact.getPlace().trim());
                    break;
                }
            }
            for (EventFact fact : person.getEventsFacts()) {
                if ("RELI".equals(fact.getTag())) {
                    String value = fact.getValue();
                    if (value == null || "Islam".equalsIgnoreCase(value)) religionIslam.setChecked(true);
                    else if ("Christianity".equalsIgnoreCase(value)) religionChristianity.setChecked(true);
                    else if ("Judaism".equalsIgnoreCase(value)) religionJudaism.setChecked(true);
                    else religionOther.setChecked(true);
                } else if ("_FREE".equals(fact.getTag())) {
                    initialFreedomValue = fact.getValue();
                    updateFreedomSpinner();
                } else if ("_PREG".equals(fact.getTag())) {
                    pregnantSwitch.setChecked("Y".equals(fact.getValue()));
                } else if ("_DISA".equals(fact.getTag())) {
                    if ("Y".equals(fact.getValue())) statusDisappeared.setChecked(true);
                } else if ("_MASTER".equals(fact.getTag()) || "_LIBERATOR".equals(fact.getTag())) {
                    bondId = fact.getValue();
                    if (bondId != null && bondId.startsWith("@")) bondId = bondId.substring(1, bondId.length() - 1);
                    Person master = gc.getPerson(bondId);
                    if (master != null) {
                        bondName.setText(U.properName(master));
                        bondDelete.setVisibility(View.VISIBLE);
                        bondButton.setText(R.string.modify);
                    }
                }
            }
        }
        birthDateEditor.initialize(birthDate, findViewById(R.id.editor_birthAlert));
        deathDateEditor.initialize(deathDate, findViewById(R.id.editor_deathAlert));
        pregnantSwitch.setEnabled(sexFemale.isChecked());
    }

    private void disableDeath() {
        findViewById(R.id.editor_death).setVisibility(View.GONE);
        birthPlace.setImeOptions(EditorInfo.IME_ACTION_DONE);
        birthPlace.setNextFocusForwardId(0);
        birthPlace.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) save();
            return false;
        });
    }

    private void enableDeath() {
        birthPlace.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        birthPlace.setNextFocusForwardId(R.id.editor_deathDate);
        birthPlace.setOnEditorActionListener(null);
        findViewById(R.id.editor_death).setVisibility(View.VISIBLE);
    }

    private void save() {
        if (!TreeUtil.INSTANCE.isGlobalGedcomOk(this::save)) return;

        String givenName = givenNameView.getText().toString().trim();
        String surname = surnameView.getText().toString().trim();
        Name name = null;
        if (person.getNames().isEmpty()) {
            if (!givenName.isEmpty() || !surname.isEmpty()) {
                List<Name> names = new ArrayList<>();
                name = new Name();
                names.add(name);
                person.setNames(names);
            }
        } else {
            name = person.getNames().get(0);
        }
        if (name != null) {
            if (nameFromPieces) {
                name.setGiven(givenName);
                name.setSurname(surname);
            } else {
                String value = "";
                if (!surname.isEmpty()) value = "/" + surname + "/";
                if (surnameBefore) value += " " + givenName;
                else {
                    value = givenName + " " + value;
                    if (!nameSuffix.isEmpty()) value += " " + nameSuffix;
                }
                name.setValue(value.trim());
            }
        }

        String chosenGender = null;
        if (sexMale.isChecked()) chosenGender = "M";
        else if (sexFemale.isChecked()) chosenGender = "F";
        else if (sexUnknown.isChecked()) chosenGender = "U";
        else if (sexHermaphrodite.isChecked()) chosenGender = "H";
        if (chosenGender != null) {
            boolean missingSex = true;
            for (EventFact fact : person.getEventsFacts()) {
                if (fact.getTag().equals("SEX")) {
                    fact.setValue(chosenGender);
                    missingSex = false;
                }
            }
            if (missingSex) {
                EventFact sex = new EventFact();
                sex.setTag("SEX");
                sex.setValue(chosenGender);
                person.addEventFact(sex);
            }
            FamilyUtil.INSTANCE.updateSpouseRoles(person);
        }

        birthDateEditor.finishEditing();
        String date = birthDate.getText().toString().trim();
        String place = birthPlace.getText().toString().trim();
        boolean found = false;
        for (EventFact fact : person.getEventsFacts()) {
            if (fact.getTag().equals("BIRT")) {
                fact.setDate(date);
                fact.setPlace(place);
                EventUtilKt.cleanUpFields(fact);
                found = true;
                break;
            }
        }
        if (!found && (!date.isEmpty() || !place.isEmpty())) {
            EventFact birth = new EventFact();
            birth.setTag("BIRT");
            birth.setDate(date);
            birth.setPlace(place);
            EventUtilKt.cleanUpFields(birth);
            person.addEventFact(birth);
        }

        deathDateEditor.finishEditing();
        date = deathDate.getText().toString().trim();
        place = deathPlace.getText().toString().trim();
        found = false;
        for (EventFact fact : person.getEventsFacts()) {
            if (fact.getTag().equals("DEAT")) {
                if (!statusDead.isChecked()) {
                    person.getEventsFacts().remove(fact);
                } else {
                    fact.setDate(date);
                    fact.setPlace(place);
                    EventUtilKt.cleanUpFields(fact);
                }
                found = true;
                break;
            }
        }
        if (!found && statusDead.isChecked()) {
            EventFact death = new EventFact();
            death.setTag("DEAT");
            death.setDate(date);
            death.setPlace(place);
            EventUtilKt.cleanUpFields(death);
            person.addEventFact(death);
        }

        String religion = null;
        if (religionIslam.isChecked()) religion = "Islam";
        else if (religionChristianity.isChecked()) religion = "Christianity";
        else if (religionJudaism.isChecked()) religion = "Judaism";
        else if (religionOther.isChecked()) religion = "Other";
        PersonUtil.saveFact(person, "RELI", religion);

        int freedomPos = freedomSpinner.getSelectedItemPosition();
        String selectedFreedom = currentFreedomOptions.get(freedomPos);
        String freedomValue = "Free";
        if (selectedFreedom.equals(getString(R.string.raqeeq))) freedomValue = "Raqeeq";
        else if (selectedFreedom.equals(getString(R.string.amat))) freedomValue = "Amat";
        else if (selectedFreedom.equals(getString(R.string.oum_al_walad))) freedomValue = "Oum al-walad";
        else if (selectedFreedom.equals(getString(R.string.mou3taq)) || selectedFreedom.equals(getString(R.string.mou3taqa))) freedomValue = "Mou3taq";

        String bIdRef = bondId != null ? "@" + bondId + "@" : null;
        
        PersonUtil.saveFact(person, "_FREE", freedomValue);
        PersonUtil.saveFact(person, "_MASTER", (freedomValue.equals("Raqeeq") || freedomValue.equals("Amat") || freedomValue.equals("Oum al-walad")) ? bIdRef : null);
        PersonUtil.saveFact(person, "_LIBERATOR", (freedomValue.equals("Mou3taq")) ? bIdRef : null);

        PersonUtil.saveFact(person, "_PREG", (sexFemale.isChecked() && pregnantSwitch.isChecked()) ? "Y" : null);
        PersonUtil.saveFact(person, "_DISA", statusDisappeared.isChecked() ? "Y" : null);
        PersonUtil.saveFact(person, "_HERM", null);

        Object[] modifications = {person, null};
        if (personId == null || relation != null) {
            String newId = U.newID(gc, Person.class);
            person.setId(newId);
            gc.addPerson(person);
            if (Global.settings.getCurrentTree().root == null) Global.settings.getCurrentTree().root = newId;
            Global.settings.save();
            if (fromFamilyActivity) {
                Family family = gc.getFamily(familyId);
                FamilyUtil.INSTANCE.linkPerson(person, family, relation);
                modifications[1] = family;
            } else if (relation != null)
                modifications = addRelative(personId, newId, familyId, relation, getIntent().getStringExtra(Extra.DESTINATION));
        } else
            Global.indi = person.getId();
        TreeUtil.INSTANCE.save(true, modifications);
        getOnBackPressedDispatcher().onBackPressed();
    }

    public static Object[] addRelative(String pivotId, String newId, String familyId, Relation relation, String destination) {
        Global.indi = pivotId;
        Person newPerson = gc.getPerson(newId);
        if (destination != null && destination.startsWith("NEW_FAMILY_OF")) {
            pivotId = destination.substring(13);
            relation = relation == Relation.SIBLING ? Relation.CHILD : relation;
        } else if (destination != null && destination.equals("EXISTING_FAMILY")) {
            newId = null;
            newPerson = null;
        } else if (familyId != null) {
            pivotId = null;
        }
        Family family = familyId != null ? gc.getFamily(familyId) : FamilyUtil.INSTANCE.createNewFamily();
        Person pivot = gc.getPerson(pivotId);
        SpouseRef spouseRef1 = new SpouseRef(), spouseRef2 = new SpouseRef();
        ChildRef childRef1 = new ChildRef(), childRef2 = new ChildRef();
        ParentFamilyRef parentFamilyRef = new ParentFamilyRef();
        SpouseFamilyRef spouseFamilyRef = new SpouseFamilyRef();
        parentFamilyRef.setRef(family.getId());
        spouseFamilyRef.setRef(family.getId());

        switch (relation) {
            case PARENT:
                spouseRef1.setRef(newId);
                childRef1.setRef(pivotId);
                if (newPerson != null) newPerson.addSpouseFamilyRef(spouseFamilyRef);
                if (pivot != null) pivot.addParentFamilyRef(parentFamilyRef);
                break;
            case SIBLING:
                childRef1.setRef(pivotId);
                childRef2.setRef(newId);
                if (pivot != null) pivot.addParentFamilyRef(parentFamilyRef);
                if (newPerson != null) newPerson.addParentFamilyRef(parentFamilyRef);
                break;
            case PARTNER:
                spouseRef1.setRef(pivotId);
                spouseRef2.setRef(newId);
                if (pivot != null) pivot.addSpouseFamilyRef(spouseFamilyRef);
                if (newPerson != null) newPerson.addSpouseFamilyRef(spouseFamilyRef);
                break;
            case CHILD:
                spouseRef1.setRef(pivotId);
                childRef1.setRef(newId);
                if (pivot != null) pivot.addSpouseFamilyRef(spouseFamilyRef);
                if (newPerson != null) newPerson.addParentFamilyRef(parentFamilyRef);
        }

        if (spouseRef1.getRef() != null) FamilyUtil.INSTANCE.addSpouse(family, spouseRef1);
        if (spouseRef2.getRef() != null) FamilyUtil.INSTANCE.addSpouse(family, spouseRef2);
        if (childRef1.getRef() != null) family.addChild(childRef1);
        if (childRef2.getRef() != null) family.addChild(childRef2);

        if (relation == Relation.PARENT || relation == Relation.SIBLING)
            Global.familyNum = gc.getPerson(Global.indi).getParentFamilies(gc).indexOf(family);
        else Global.familyNum = 0;

        Set<Object> modified = new HashSet<>();
        if (pivot != null && newPerson != null) Collections.addAll(modified, family, pivot, newPerson);
        else if (pivot != null) Collections.addAll(modified, family, pivot);
        else if (newPerson != null) Collections.addAll(modified, family, newPerson);
        return modified.toArray();
    }
}
