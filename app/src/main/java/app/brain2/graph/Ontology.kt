package app.brain2.graph

/**
 * Brain2 Life Ontology — the single source of truth for what the context graph can contain (docs/ontology.md).
 *
 * Everything that touches the graph reads from here instead of keeping its own list:
 *  - the Relate schema ([ddl]): one label per class (plus the shared `Entity` label), one relationship type per
 *    predicate, uniqueness constraints on ids — and [guard], which refuses any edge outside domain × range before
 *    it is written (Relate is schema-optional, so the ontology is enforced in code, in one place);
 *  - the Validator (predicate vocabulary, synonyms, inverse swaps, family qualifiers, endpoint-type inference);
 *  - RelationRules (evidence wording and domain/range checks);
 *  - the B10 benchmark (symmetric predicates) and the graph queries (labels and edge types);
 *  - the extraction prompt, which a unit test keeps in step with [relations] (changing prompt text would re-run extraction).
 *
 * Terms map to public vocabularies (schema.org, FOAF, PROV-O, OWL-Time) so the graph can be exported as JSON-LD.
 * The class layer follows the POLE+O pattern (Person, Object, Location, Event, Organization) used by Neo4j Labs'
 * create-context-graph, specialised for one person's life.
 */
object Ontology {
    const val VERSION = "brain2-life-ontology.v1"

    // ---------------------------------------------------------------- classes

    /** Entity classes. [code] is the type stored in Room; [table] is the node label in Relate. */
    enum class Cls(val code: String, val table: String, val parent: String?, val standard: String, val doc: String) {
        PERSON("person", "Person", "Agent", "schema:Person, foaf:Person", "A human being, including the writer (\"You\", self = true)."),
        ORGANIZATION("org", "Organization", "Agent", "schema:Organization, foaf:Organization", "A company, shop, clinic, school or team."),
        PLACE("place", "Place", null, "schema:Place", "A city, area, venue or address."),
        PROJECT("project", "Project", null, "schema:Project", "A piece of work or a personal endeavour with a goal."),
        HEALTH("health", "HealthItem", null, "schema:MedicalEntity", "A condition, medication or treatment."),
        TOPIC("topic", "Topic", null, "schema:DefinedTerm", "A subject the writer keeps returning to."),
        THING("thing", "Thing", null, "schema:Thing", "A named object, document or item (a book, a car, a contract).");

        companion object {
            fun of(code: String?): Cls? = entries.firstOrNull { it.code == code }
        }
    }

    /** Abstract superclass used in domains and ranges: anything that can act (schema:Agent / foaf:Agent). */
    val AGENT = setOf(Cls.PERSON, Cls.ORGANIZATION)

    /**
     * The label every entity node carries besides its class label. In Neo4j Cypher `(e:Person:Organization)` means
     * *both* labels, not either, so queries over all entities match `(e:Entity)` instead.
     */
    const val ENTITY_LABEL = "Entity"

    // ---------------------------------------------------------------- relationships

    /**
     * A typed relationship between two entities.
     * @param functional at most one *current* value per subject (a new one supersedes the old: valid_to is set) — R25.3.
     * @param cue wording that must appear in the evidence quote for a model-proposed edge to be accepted.
     * @param synonyms model outputs that mean this predicate; [inverseSynonyms] mean it with subject and object swapped.
     */
    data class Rel(
        val id: String,
        val domain: Set<Cls>,
        val range: Set<Cls>,
        val standard: String,
        val doc: String,
        val cue: Regex,
        val symmetric: Boolean = false,
        val functional: Boolean = false,
        val qualified: Boolean = false,
        val synonyms: Set<String> = emptySet(),
        val inverseSynonyms: Set<String> = emptySet(),
    ) {
        val table: String get() = id.uppercase()
        fun allows(subject: Cls?, obj: Cls?) = (subject == null || subject in domain) && (obj == null || obj in range)
    }

    private fun cue(words: String) = Regex("\\b($words)\\b")
    private val P = setOf(Cls.PERSON)

    val relations: List<Rel> = listOf(
        Rel("family_of", P, P, "schema:relatedTo (schema:parent, schema:sibling, schema:spouse…)",
            "Subject is a relative of object; qualifier = the subject's role (mother, sister, aunt…).",
            cue("mum|mom|mother|dad|father|sister|brother|aunt|uncle|cousin|niece|nephew|gran|nan|grandma|grandpa|grandmother|grandfather|daughter|son|wife|husband|sibling|family"),
            qualified = true, synonyms = setOf("family", "relative_of", "related_to")),
        Rel("partner_of", P, P, "schema:spouse", "Current romantic partner or spouse.",
            Regex("\\b(partner|boyfriend|girlfriend|husband|wife|fianc[eé]e?|married|dating|together)\\b"), symmetric = true, functional = true,
            synonyms = setOf("partner", "girlfriend_of", "boyfriend_of", "married_to", "spouse_of")),
        Rel("ex_partner_of", P, P, "schema:knows (former partner)", "A former partner.",
            Regex("\\b(ex|breakup|break-up|broke up|split|divorce)"), symmetric = true,
            synonyms = setOf("ex_of", "ex", "former_partner_of")),
        Rel("friend_of", P, P, "foaf:knows", "A friend.", cue("friend|friends|mate|bestie"), symmetric = true,
            synonyms = setOf("friend", "best_friend_of", "knows")),
        Rel("colleague_of", P, P, "schema:colleague", "Works with the object.",
            cue("colleague|coworker|co-worker|teammate|works with|team"), symmetric = true,
            synonyms = setOf("colleague", "coworker_of", "works_with")),
        Rel("manages", P, P, "schema:employee (inverse of reports-to)", "Subject is the object's manager.",
            Regex("\\b(manager|boss|manages|managing|line manager|reports? to)\\b"),
            synonyms = setOf("boss_of", "manager_of", "supervises"), inverseSynonyms = setOf("reports_to", "managed_by")),
        Rel("works_at", P, setOf(Cls.ORGANIZATION, Cls.PROJECT, Cls.THING, Cls.PLACE), "schema:worksFor",
            "Subject is employed by or works for the object.",
            Regex("\\b(works? (at|for)|working (at|for)|job (at|with)|contact (there|at)|employed|employee|joined|staff at|my company|" +
                "started (at|with)|runs?|running|heads?|leads?|head of|based at)\\b"),
            functional = true, synonyms = setOf("works_for", "employed_by", "employee_of", "contact_at", "works_in")),
        Rel("client_of", setOf(Cls.ORGANIZATION, Cls.PERSON), P, "schema:customer (inverse)",
            "Subject buys services from the object (e.g. a company that hired the writer).",
            Regex("\\b(client|contract|freelance|invoice|commission)"), synonyms = setOf("client", "customer_of")),
        Rel("lives_in", P, setOf(Cls.PLACE, Cls.THING), "schema:homeLocation", "Where the subject lives now.",
            cue("live|lives|living|house|flat|home|hers|his|moved|place in"), functional = true,
            synonyms = setOf("lives_at", "resides_in", "home_in")),
        Rel("owns", AGENT, setOf(Cls.THING, Cls.PLACE, Cls.ORGANIZATION, Cls.PROJECT), "schema:owns", "Subject owns the object.",
            Regex("\\b(my|her|his|their|own|owns|bought|lent|copy of)\\b|'s\\b"), synonyms = setOf("owner_of")),
        Rel("located_in", setOf(Cls.ORGANIZATION, Cls.PLACE, Cls.THING), setOf(Cls.PLACE), "schema:containedInPlace / schema:location",
            "Where an organisation, place or thing is.", cue("in|at|on"), synonyms = setOf("in", "based_in")),
        Rel("part_of", setOf(Cls.ORGANIZATION, Cls.PROJECT, Cls.THING, Cls.PLACE), setOf(Cls.ORGANIZATION, Cls.PROJECT, Cls.THING),
            "schema:isPartOf / schema:parentOrganization", "Subject is a part, branch or sub-project of the object.",
            cue("part of|studio|team|branch|division|opening|of")),
    )

    val PREDICATES: Set<String> = relations.map { it.id }.toSet()
    val SYMMETRIC: Set<String> = relations.filter { it.symmetric }.map { it.id }.toSet()
    fun rel(id: String): Rel? = relations.firstOrNull { it.id == id }

    /** All entity-to-entity relationship types, as a Cypher type union, e.g. `[:FAMILY_OF|FRIEND_OF|…]`. */
    val REL_TYPES = relations.joinToString("|") { it.table }

    /** Allowed qualifier values for family_of (the subject's role), with the common informal forms mapped onto them. */
    val FAMILY_ROLES: Map<String, String> = mapOf(
        "mother" to "mother", "mum" to "mother", "mom" to "mother", "father" to "father", "dad" to "father",
        "sister" to "sister", "brother" to "brother", "sibling" to "sibling", "aunt" to "aunt", "auntie" to "aunt", "uncle" to "uncle",
        "cousin" to "cousin", "daughter" to "daughter", "son" to "son", "child" to "child", "parent" to "parent",
        "grandmother" to "grandmother", "gran" to "grandmother", "nan" to "grandmother", "grandma" to "grandmother",
        "grandfather" to "grandfather", "grandpa" to "grandfather", "niece" to "niece", "nephew" to "nephew",
        "wife" to "wife", "husband" to "husband",
    )

    /** rdfs:domain / rdfs:range entailment: the class an untyped endpoint must have for this predicate. */
    fun inferClass(predicate: String, asSubject: Boolean): Cls =
        rel(predicate)?.let { if (asSubject) it.domain.first() else it.range.first() } ?: Cls.THING

    /** Does the ontology allow this edge? Unknown types (null) are not held against it. */
    fun allows(predicate: String, subjectCode: String?, objectCode: String?): Boolean =
        rel(predicate)?.allows(Cls.of(subjectCode), Cls.of(objectCode)) ?: false

    /**
     * The write-time gate for typed edges (domain × range): returns null when
     * `subject -[predicate]-> object` is allowed, otherwise the reason it is refused. Every typed edge the
     * context graph writes passes through here.
     */
    fun guard(predicate: String, subject: Cls, obj: Cls): String? {
        val r = rel(predicate) ?: return "unknown predicate $predicate"
        return if (r.allows(subject, obj)) null
        else "${subject.table} -[${r.table}]-> ${obj.table} is outside the ontology (domain ${r.domain.joinToString("|") { it.table }}, " +
            "range ${r.range.joinToString("|") { it.table }})"
    }

    // ---------------------------------------------------------------- facts, roles, traces

    /** Fact classes (reified, event-centric statements with provenance). */
    val FACT_TYPES: Map<String, String> = linkedMapOf(
        "Event" to "schema:Event — something that happened",
        "Decision" to "schema:ChooseAction — a choice the writer made",
        "Commitment" to "schema:PlanAction — something someone promised or must do",
        "Instruction" to "schema:HowTo — how to do something / a rule to follow",
        "Feeling" to "schema:Comment — how the writer felt",
        "Observation" to "schema:Observation — something noticed or learned",
        "Purchase" to "schema:BuyAction — money spent",
    )

    /** How an entity takes part in a fact (INVOLVES.role), derived from its class. */
    fun roleOf(cls: Cls?): String = when (cls) {
        Cls.PLACE -> "at"
        Cls.PROJECT -> "for"
        else -> "about"
    }

    /** Decision-trace edges between facts (LINK.kind). */
    val LINK_KINDS: Map<String, String> = linkedMapOf(
        "because" to "prov:wasInfluencedBy — the reason for a decision",
        "led_to" to "the source fact caused the target",
        "fulfils" to "an event that keeps a commitment",
        "supersedes" to "a newer fact replaces an older one (OWL-Time interval ends)",
        "contradicts" to "two facts disagree; shown to the user, never auto-resolved",
    )

    /** Provenance: every edge and fact says where it came from (prov:wasAttributedTo). */
    val SOURCES = mapOf("model" to "proposed by the on-device model and verified by code", "rule" to "deterministic pattern", "user" to "confirmed or written by the user")

    // ---------------------------------------------------------------- Relate schema

    /**
     * Idempotent schema generated from the ontology (design.md §4.4), run on every open. Relate is schema-optional:
     * properties need no declaration, so the schema is identity (uniqueness constraints) plus lookup indexes; the
     * domain × range rules live in [guard].
     */
    fun ddl(): List<String> = buildList {
        add("CREATE CONSTRAINT meta_key IF NOT EXISTS FOR (n:Meta) REQUIRE n.key IS UNIQUE")
        add("CREATE CONSTRAINT entity_id IF NOT EXISTS FOR (n:$ENTITY_LABEL) REQUIRE n.id IS UNIQUE")
        add("CREATE CONSTRAINT fact_id IF NOT EXISTS FOR (n:Fact) REQUIRE n.id IS UNIQUE")
        add("CREATE CONSTRAINT note_id IF NOT EXISTS FOR (n:Note) REQUIRE n.id IS UNIQUE")
        add("CREATE INDEX fact_note IF NOT EXISTS FOR (n:Fact) ON (n.note_id)")
        Cls.entries.forEach { add("CREATE INDEX ${it.table.lowercase()}_id IF NOT EXISTS FOR (n:${it.table}) ON (n.id)") }
    }
}
