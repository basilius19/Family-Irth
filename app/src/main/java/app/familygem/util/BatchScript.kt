package app.familygem.util

import app.familygem.DateConverter
import app.familygem.U
import org.folg.gedcom.model.EventFact
import org.folg.gedcom.model.Gedcom
import org.folg.gedcom.model.Person
import org.joda.time.LocalDate

enum class ScriptAttribute {
    STATE, SEX, AGE, RELIGION, FREEDOM
}

enum class ScriptOperator {
    NONE, EQUALS, GREATER_THAN, SMALLER_THAN
}

enum class PersonState(val value: String) {
    ALIVE("Alive"), DEAD("Dead"), DISAPPEARED("Disappeared")
}

class BatchScript(
    val filterAttribute: ScriptAttribute?,
    val filterOperator: ScriptOperator,
    val filterValue: Any?,
    val setAttribute: ScriptAttribute,
    val setValue: Any
) {
    fun execute(gedcom: Gedcom) {
        gedcom.people.forEach { person ->
            if (matches(person)) {
                apply(person)
            }
        }
    }

    private fun matches(person: Person): Boolean {
        if (filterAttribute == null || filterOperator == ScriptOperator.NONE) return true
        
        val actualValue = getAttributeValue(person, filterAttribute) ?: return false
        
        return when (filterOperator) {
            ScriptOperator.EQUALS -> actualValue == filterValue
            ScriptOperator.GREATER_THAN -> compare(actualValue, filterValue) > 0
            ScriptOperator.SMALLER_THAN -> compare(actualValue, filterValue) < 0
            else -> true
        }
    }

    private fun getAttributeValue(person: Person, attribute: ScriptAttribute): Any? {
        return when (attribute) {
            ScriptAttribute.STATE -> {
                if (person.eventsFacts.any { it.tag == "DEAT" }) PersonState.DEAD
                else if (person.eventsFacts.any { it.tag == "_DISA" }) PersonState.DISAPPEARED
                else PersonState.ALIVE
            }
            ScriptAttribute.SEX -> person.eventsFacts.find { it.tag == "SEX" }?.value ?: "U"
            ScriptAttribute.AGE -> {
                val birthDate = person.eventsFacts.find { it.tag == "BIRT" }?.date
                if (birthDate != null) {
                    val dc = DateConverter(birthDate)
                    val birthYear = dc.getYear()
                    if (birthYear != 0) LocalDate.now().year - birthYear else null
                } else null
            }
            ScriptAttribute.RELIGION -> person.eventsFacts.find { it.tag == "RELI" }?.value
            ScriptAttribute.FREEDOM -> person.eventsFacts.find { it.tag == "_FREE" }?.value
        }
    }

    private fun compare(v1: Any, v2: Any?): Int {
        if (v1 is Int && v2 is Int) return v1.compareTo(v2)
        if (v1 is String && v2 is String) return v1.compareTo(v2)
        return 0
    }

    private fun apply(person: Person) {
        var changed = false
        when (setAttribute) {
            ScriptAttribute.STATE -> {
                val state = setValue as PersonState
                val hasDeat = person.eventsFacts.any { it.tag == "DEAT" }
                val hasDisa = person.eventsFacts.any { it.tag == "_DISA" }
                
                when (state) {
                    PersonState.ALIVE -> {
                        if (hasDeat || hasDisa) {
                            person.eventsFacts.removeAll { it.tag == "DEAT" || it.tag == "_DISA" }
                            changed = true
                        }
                    }
                    PersonState.DEAD -> {
                        if (hasDisa) {
                            person.eventsFacts.removeAll { it.tag == "_DISA" }
                            changed = true
                        }
                        if (!hasDeat) {
                            val death = EventFact()
                            death.tag = "DEAT"
                            death.value = "Y"
                            person.addEventFact(death)
                            changed = true
                        }
                    }
                    PersonState.DISAPPEARED -> {
                        if (hasDeat) {
                            person.eventsFacts.removeAll { it.tag == "DEAT" }
                            changed = true
                        }
                        if (!hasDisa) {
                            PersonUtil.saveFact(person, "_DISA", "Y")
                            changed = true
                        }
                    }
                }
            }
            ScriptAttribute.SEX -> {
                val oldSex = person.eventsFacts.find { it.tag == "SEX" }?.value
                if (oldSex != setValue) {
                    PersonUtil.saveFact(person, "SEX", setValue as String)
                    changed = true
                }
            }
            ScriptAttribute.RELIGION -> {
                val oldReli = person.eventsFacts.find { it.tag == "RELI" }?.value
                if (oldReli != setValue) {
                    PersonUtil.saveFact(person, "RELI", setValue as String)
                    changed = true
                }
            }
            ScriptAttribute.FREEDOM -> {
                val oldFree = person.eventsFacts.find { it.tag == "_FREE" }?.value
                if (oldFree != setValue) {
                    PersonUtil.saveFact(person, "_FREE", setValue as String)
                    changed = true
                }
            }
            ScriptAttribute.AGE -> {
                val age = setValue as Int
                val birthYear = LocalDate.now().year - age
                val birthFact = person.eventsFacts.find { it.tag == "BIRT" }
                if (birthFact != null) {
                    if (birthFact.date != birthYear.toString()) {
                        birthFact.date = birthYear.toString()
                        changed = true
                    }
                } else {
                    val birth = EventFact()
                    birth.tag = "BIRT"
                    birth.date = birthYear.toString()
                    person.addEventFact(birth)
                    changed = true
                }
            }
        }
        if (changed) {
            ChangeUtil.updateChangeDate(person)
        }
    }
}
