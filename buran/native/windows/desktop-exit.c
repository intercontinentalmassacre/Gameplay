typedef void *Handle;
typedef unsigned long Dword;
typedef unsigned short Wchar;
typedef __SIZE_TYPE__ Size;

typedef struct {
    Dword size;
    Wchar *reserved, *desktop, *title;
    Dword x, y, width, height, columns, rows, fill, flags;
    unsigned short show, reserved_size;
    unsigned char *reserved_data;
    Handle input, output, error;
} StartupInfo;

typedef struct {
    Handle process, thread;
    Dword process_id, thread_id;
} ProcessInfo;

typedef struct {
    long long user, kernel, period_user, period_kernel;
    Dword faults, total, active, terminated;
} JobAccounting;

typedef struct {
    struct {
        long long process_time, job_time;
        Dword flags;
        Size min_working_set, max_working_set;
        Dword active_limit;
        Size affinity;
        Dword priority, scheduling;
    } basic;
    unsigned long long io[6];
    Size process_memory, job_memory, peak_process_memory, peak_job_memory;
} JobLimits;

typedef struct {
    long left, top, right, bottom;
} Rect;

typedef struct {
    Handle job, process;
    unsigned long long area;
} GameWindow;

#define IMPORT __declspec(dllimport)
IMPORT Wchar *__stdcall GetCommandLineW(void);
IMPORT Dword __stdcall GetEnvironmentVariableW(const Wchar *, Wchar *, Dword);
IMPORT int __stdcall CreateProcessW(const Wchar *, Wchar *, void *, void *, int,
                                    Dword, void *, const Wchar *, StartupInfo *, ProcessInfo *);
IMPORT Handle __stdcall CreateJobObjectW(void *, const Wchar *);
IMPORT int __stdcall SetInformationJobObject(Handle, int, void *, Dword);
IMPORT int __stdcall AssignProcessToJobObject(Handle, Handle);
IMPORT int __stdcall QueryInformationJobObject(Handle, int, void *, Dword, Dword *);
IMPORT Dword __stdcall ResumeThread(Handle);
IMPORT int __stdcall TerminateProcess(Handle, unsigned int);
IMPORT Dword __stdcall WaitForSingleObject(Handle, Dword);
IMPORT int __stdcall GetExitCodeProcess(Handle, Dword *);
IMPORT Handle __stdcall OpenProcess(Dword, int, Dword);
IMPORT int __stdcall QueryFullProcessImageNameW(Handle, Dword, Wchar *, Dword *);
IMPORT int __stdcall lstrcmpiW(const Wchar *, const Wchar *);
IMPORT int __stdcall IsProcessInJob(Handle, Handle, int *);
IMPORT void __stdcall Sleep(Dword);
IMPORT Handle __stdcall CreateFileW(const Wchar *, Dword, Dword, void *, Dword, Dword, Handle);
IMPORT int __stdcall WriteFile(Handle, const void *, Dword, Dword *, void *);
IMPORT int __stdcall CloseHandle(Handle);
IMPORT __declspec(noreturn) void __stdcall ExitProcess(unsigned int);
IMPORT int __stdcall EnumWindows(int (__stdcall *)(Handle, __INTPTR_TYPE__), __INTPTR_TYPE__);
IMPORT int __stdcall IsWindowVisible(Handle);
IMPORT Handle __stdcall GetWindow(Handle, unsigned int);
IMPORT long __stdcall GetWindowLongW(Handle, int);
IMPORT int __stdcall GetClassNameW(Handle, Wchar *, int);
IMPORT int __stdcall GetClientRect(Handle, Rect *);
IMPORT Dword __stdcall GetWindowThreadProcessId(Handle, Dword *);

enum {
    CREATE_SUSPENDED = 4,
    JOB_BASIC_ACCOUNTING_INFORMATION = 1,
    JOB_BASIC_PROCESS_ID_LIST = 3,
    JOB_EXTENDED_LIMIT_INFORMATION = 9,
    JOB_LIMIT_BREAKAWAY_OK = 0x800,
    JOB_LIMIT_KILL_ON_JOB_CLOSE = 0x2000,
    GENERIC_WRITE = 0x40000000,
    TRUNCATE_EXISTING = 5,
    FILE_ATTRIBUTE_NORMAL = 0x80,
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000,
    SYNCHRONIZE = 0x100000,
    GW_OWNER = 4,
    GWL_EXSTYLE = -20,
    WS_EX_TOOLWINDOW = 0x80
};

static StartupInfo startup = { .size = sizeof(StartupInfo) };
static ProcessInfo child;
static Wchar marker[32768];
static JobLimits limits = { .basic.flags = JOB_LIMIT_BREAKAWAY_OK | JOB_LIMIT_KILL_ON_JOB_CLOSE };

// Wine can put its persistent desktop in the game's job. Only disregard known
// system binaries, never a launcher child that has yet to create its window.
static int desktop_process(Handle process)
{
    Wchar path[260];
    Dword length = 260;
    return QueryFullProcessImageNameW(process, 0, path, &length) &&
        (!lstrcmpiW(path, L"C:\\windows\\system32\\explorer.exe") ||
         !lstrcmpiW(path, L"C:\\windows\\syswow64\\explorer.exe") ||
         !lstrcmpiW(path, L"C:\\windows\\system32\\tabtip.exe") ||
         !lstrcmpiW(path, L"C:\\windows\\syswow64\\tabtip.exe"));
}

static int desktop_only(Handle job)
{
    struct { Dword assigned, count; Size pid[4]; } list;
    if (!QueryInformationJobObject(job, JOB_BASIC_PROCESS_ID_LIST, &list, sizeof(list), 0) ||
        !list.count || list.count > 4 || list.count != list.assigned)
        return 0;
    for (Dword i = 0; i < list.count; i++) {
        Handle process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, (Dword)list.pid[i]);
        if (!process)
            return 0;
        int desktop = desktop_process(process);
        CloseHandle(process);
        if (!desktop)
            return 0;
    }
    return 1;
}

static int __stdcall observe_window(Handle window, __INTPTR_TYPE__ context)
{
    GameWindow *game = (GameWindow *)context;
    Rect bounds;
    Dword pid;
    Wchar window_class[32];
    if (!IsWindowVisible(window) || GetWindow(window, GW_OWNER) ||
        (GetWindowLongW(window, GWL_EXSTYLE) & WS_EX_TOOLWINDOW) ||
        !GetClientRect(window, &bounds) || bounds.right <= 0 || bounds.bottom <= 0)
        return 1;

    // Exclude standard dialogs, including crash reporters opened after the game exits.
    if (GetClassNameW(window, window_class, 32) == 6 &&
        window_class[0] == L'#' && window_class[1] == L'3' && window_class[2] == L'2' &&
        window_class[3] == L'7' && window_class[4] == L'7' && window_class[5] == L'0')
        return 1;

    unsigned long long area = (unsigned long long)bounds.right * bounds.bottom;
    if (area <= game->area || !GetWindowThreadProcessId(window, &pid) || pid == child.process_id)
        return 1;

    Handle process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | SYNCHRONIZE, 0, pid);
    if (process) {
        int in_job;
        if (IsProcessInJob(process, game->job, &in_job) && in_job && !desktop_process(process)) {
            if (game->process)
                CloseHandle(game->process);
            game->process = process;
            game->area = area;
        } else {
            CloseHandle(process);
        }
    }
    return 1;
}

static int launch(void)
{
    Dword length = GetEnvironmentVariableW(L"BURAN_DESKTOP_EXIT", marker, 32768);
    if (!length || length >= 32768)
        return 0;

    // Drop only argv[0]; cmd.exe would reinterpret metacharacters in the remaining arguments.
    Wchar *command = GetCommandLineW();
    int quoted = 0;
    for (; *command; ++command) {
        if (*command == L'"')
            quoted = !quoted;
        if (!quoted && (*command == L' ' || *command == L'\t'))
            break;
    }
    while (*command == L' ' || *command == L'\t')
        ++command;
    if (!*command)
        return 0;

    Handle job = CreateJobObjectW(0, 0);
    if (!job)
        return 0;

    Dword code, written;
    JobAccounting accounting;
    GameWindow game = { .job = job, .process = 0, .area = 0 };
    int ok = 0;
    if (!SetInformationJobObject(job, JOB_EXTENDED_LIMIT_INFORMATION, &limits, sizeof(limits)) ||
        !CreateProcessW(0, command, 0, 0, 0, CREATE_SUSPENDED, 0, 0, &startup, &child))
        goto close_job;

    if (!AssignProcessToJobObject(job, child.process)) {
        if (TerminateProcess(child.process, 1))
            WaitForSingleObject(child.process, (Dword)-1);
        goto close_child;
    }
    if (ResumeThread(child.thread) == (Dword)-1)
        goto close_child;

    // Track the largest visible main window owned by a descendant while the entire job runs.
    // Keep its process handle so the exit code survives even if the launcher exits first.
    for (;;) {
        if (!QueryInformationJobObject(job, JOB_BASIC_ACCOUNTING_INFORMATION,
                                       &accounting, sizeof(accounting), 0))
            goto close_child;
        if (!accounting.active || (accounting.active <= 4 && WaitForSingleObject(child.process, 0) == 0 &&
            (!game.process || WaitForSingleObject(game.process, 0) == 0) && desktop_only(job)))
            break;
        EnumWindows(observe_window, (__INTPTR_TYPE__)&game);
        Sleep(50);
    }
    if (WaitForSingleObject(child.process, (Dword)-1) != 0 ||
        !GetExitCodeProcess(child.process, &code))
        goto close_child;
    if (!code && game.process && (WaitForSingleObject(game.process, (Dword)-1) != 0 ||
                                  !GetExitCodeProcess(game.process, &code)))
        goto close_child;
    Handle out = CreateFileW(marker, GENERIC_WRITE, 0, 0, TRUNCATE_EXISTING, FILE_ATTRIBUTE_NORMAL, 0);
    if (out != (Handle)-1) {
        ok = WriteFile(out, &code, sizeof(code), &written, 0) && written == sizeof(code);
        CloseHandle(out);
    }

close_child:
    if (game.process)
        CloseHandle(game.process);
    CloseHandle(child.thread);
    CloseHandle(child.process);
close_job:
    CloseHandle(job);
    return ok;
}

void mainCRTStartup(void)
{
    ExitProcess(launch() ? 0 : 1);
}
