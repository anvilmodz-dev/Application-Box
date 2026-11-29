package genesys.anvil_logic.agent;

/**
 * Central constants for the OwlCat Agent.
 * File names, path keys, capacity limits and UI strings shared across the
 * interface, API connections, memory manager, tools and MCP/skills.
 */
public final class owlcat_constants {

    private owlcat_constants() { throw new AssertionError("no instances"); }

    // --- Persisted file names ---
    public static final String PROVIDERS_FILE_NAME = "owlcat_providers.json";
    public static final String MEMORY_FILE_NAME = "AGENT_MEMORY.md";
    public static final String VAULT_FILE = "harness_vault.key";

    // --- Directory segments ---
    public static final String ENV_HARNESS_DIR = "ApkBox_Environment" + java.io.File.separator + "OwlCat";
    public static final String MCP_DIR = "mcp";
    public static final String SKILLS_DIR = "skills";
    public static final String RUNTIME_MEMORY_DIR = "runtime_memory";

    // --- Capacity limits ---
    public static final int MAX_PROVIDERS = 64;
    public static final int MAX_CACHED_MODELS = 500;
    public static final int MAX_MODEL_ID_LEN = 256;
    public static final int MAX_STEPS = 28;
    public static final int MAX_CONTEXT_CHARS = 36000;
    public static final int MAX_SYSTEM_CHARS = 12000;
    public static final int MAX_HISTORY = 600;
    public static final int MAX_TOOL_OUTPUT_CHARS = 8000;
    public static final int MAX_READ_BYTES = 2 * 1024 * 1024;
    public static final int MAX_WRITE_BYTES = 4 * 1024 * 1024;
    public static final int MAX_TREE_ENTRIES = 4000;
    public static final int MAX_SEARCH_HITS = 200;
    public static final int MAX_SEARCH_FILES = 5000;
    public static final int MAX_EXEC_OUTPUT = 120_000;
    public static final int MAX_EXEC_SECONDS = 60;
    public static final int MAX_QUERY_LEN = 512;
    public static final int MAX_PATTERN_LEN = 256;
    public static final int INJECT_MAX_CHARS = 6000;
    public static final int RUNTIME_MAX_CHARS = 12000;
    public static final int MAX_FILE_BYTES = 1_000_000;

    // --- Timeouts (ms) ---
    public static final int CONNECT_TIMEOUT_MS = 12_000;
    public static final int READ_TIMEOUT_MS = 45_000;
    public static final int RETRY_MAX = 2;
    public static final int PRUNE_HOURS = 2;
    public static final int MAX_ACTIVE_SESSIONS = 32;
    public static final long PRUNE_MILLIS = PRUNE_HOURS * 60L * 60 * 1000;

    // --- UI constants ---
    public static final String TITLE = "OWLCAT REVERSE ENGINEERING HARNESS";
    public static final String SUBTITLE = "";
    public static final String BACK_BUTTON = "Back to Panels";
    public static final String CHAT_TITLE = "Chat  -  full memory, streaming, tool-aware  -  OpenRouter + all providers";
    public static final String PROVIDERS_TITLE = "Providers  -  OpenRouter + custom";
    public static final String MEMORY_TITLE = "Memory";
    public static final String PROJECT_LABEL = "Project:";
    public static final String PROMPT_TITLE = "Prompt  - > type below, hint disappears on typing (no deletion needed)";
    public static final String HINT_TEXT = "Enter = send  \u00B7  Shift+Enter = newline  \u00B7  project required for edits";
    public static final String PLACEHOLDER_PROMPT = "Enter prompt here [ use gpt 4.1 mini for coding ]";
    public static final String STATE_IDLE = "IDLE";
    public static final String STATE_THINKING = "THINKING";
    public static final String STATE_TOOL_EXEC = "EDITING";
    public static final String STATE_DONE = "DONE";
    public static final String STATE_ERROR = "ERROR";
    public static final String STATE_CANCELLED = "STOPPED";
    public static final String PERMISSION_TITLE = "Permission Required - OwlCat Harness";
    public static final String PERMISSION_HEADER = "Agent wants outside access";
    public static final String PERMISSION_SUB = "Sandboxed to project root - approve only if you requested it";
    public static final String PERMISSION_INFO = "Why this? OwlCat is sandboxed to your project folder for safety. "
            + "Outside writes (e.g., Desktop) can affect system files. Allow only if you asked for a Desktop/file operation "
            + "or trust this step. You can Deny to keep the agent inside the project.";

    // --- Cache keys ---
    public static final String CACHE_OWLCAT_PROJECT = "owlcat_project";
    public static final String CACHE_OWLCAT_PROVIDER = "owlcat_provider";
    public static final String CACHE_OWLCAT_MODEL = "owlcat_model";
    /** providerId::modelId - survives provider reordering and duplicate model ids. */
    public static final String CACHE_OWLCAT_MODEL_KEY = "owlcat_model_key";
    public static final String CACHE_OWLCAT_EFFORT = "owlcat_effort";
    public static final String CACHE_OWLCAT_WORKSPACES = "owlcat_workspaces";
    /** Newline separated absolute paths the user allowed for outside-project access. */
    public static final String CACHE_OWLCAT_ALLOWED_PATHS = "owlcat_allowed_paths";
    /** "true" when outside-project operations must ask the user first (default). */
    public static final String CACHE_OWLCAT_ASK_OUTSIDE = "owlcat_ask_outside";
    /** Encrypted API key mirror, one entry per provider id. */
    public static final String CACHE_KEY_PREFIX = "owlcat_key_";
    public static final String MEMORY_CACHE_KEY_PREFIX = "harness_memory_file_";
}
