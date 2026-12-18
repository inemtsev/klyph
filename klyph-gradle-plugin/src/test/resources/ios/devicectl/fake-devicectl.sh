#!/bin/bash
# Stands in for `xcrun devicectl` in IosDeviceRunTest. The first argument names the scenario;
# the rest are devicectl's. Every call is written to calls.txt beside this script.
#
# The lock scenarios count the launches and lock state questions in launches.txt and asks.txt:
#   locked        every launch is refused as locked, and the phone reads locked.
#   unlock-later  the first launch is refused and the phone reads locked once, then unlocked.
#   flag-stuck    the phone always reads locked; the second launch starts the app.
#   no-lockstate  the lock state cannot be asked; the second launch starts the app.
#   lock-unreachable-once  as unlock-later, but the first lock state question cannot reach the phone.
#
# The reach scenarios fail with CoreDeviceError 4000. Its description is recorded in
# lockstate-unreachable.json; the console layout around it follows launch-locked.console.
#   install-unreachable-once  the first install cannot reach the phone, the second works.
#   launch-unreachable-once   the first launch cannot reach the phone, the second runs the app.
#   unreachable               no install reaches the phone.

unreachable() {
    echo "ERROR: A connection to this device could not be established. (com.apple.dt.CoreDeviceError error 4000 (0xFA0))"
    echo "       DeviceIdentifier = 11110001-0000-4000-8000-000000000001"
}
scenario="$1"
shift
dir="$(cd "$(dirname "$0")" && pwd)"
echo "$*" >> "$dir/calls.txt"

json=""
destination=""
previous=""
for argument in "$@"; do
    [ "$previous" = "--json-output" ] && json="$argument"
    [ "$previous" = "--destination" ] && destination="$argument"
    previous="$argument"
done

result() {
    printf '{"info":{"outcome":"success"},"result":{"terminationResult":%s}}\n' "$1" > "$json"
}

case "$1 $2" in
    "device install")
        echo x >> "$dir/installs.txt"
        installs=$(wc -l < "$dir/installs.txt")
        if [ "$scenario" = "unreachable" ] || { [ "$scenario" = "install-unreachable-once" ] && [ "$installs" -eq 1 ]; }; then
            unreachable
            exit 1
        fi
        if [ "$scenario" = "install-fails" ]; then
            echo "ERROR: The application could not be installed: no space left." >&2
            exit 1
        fi
        echo "App installed:"
        exit 0
        ;;
    "device copy")
        if [ "$scenario" = "screenshot-empty" ]; then
            : > "$destination"
            echo "File received from Device"
            exit 0
        fi
        printf 'PNG' > "$destination"
        echo "File received from Device"
        echo "$destination"
        exit 0
        ;;
    "device info")
        echo x >> "$dir/asks.txt"
        asks=$(wc -l < "$dir/asks.txt")
        case "$scenario" in
            no-lockstate)
                echo "ERROR: The specified device was not found." >&2
                exit 1
                ;;
            unlock-later) [ "$asks" -gt 1 ] && state=unlocked || state=locked ;;
            lock-unreachable-once)
                if [ "$asks" -eq 1 ]; then
                    cp "$dir/lockstate-unreachable.json" "$json"
                    unreachable >&2
                    exit 1
                fi
                state=unlocked
                ;;
            *) state=locked ;;
        esac
        cp "$dir/lockstate-$state.json" "$json"
        exit 0
        ;;
    "device process")
        echo x >> "$dir/launches.txt"
        launches=$(wc -l < "$dir/launches.txt")
        case "$scenario" in
            install-unreachable-once) scenario=exit0 ;;
            locked)
                cat "$dir/launch-locked.console"
                exit 1
                ;;
            launch-unreachable-once)
                if [ "$launches" -eq 1 ]; then
                    unreachable
                    exit 1
                fi
                scenario=exit0
                ;;
            unlock-later | flag-stuck | no-lockstate | lock-unreachable-once)
                if [ "$launches" -eq 1 ]; then
                    cat "$dir/launch-locked.console"
                    exit 1
                fi
                scenario=exit0
                ;;
        esac
        ;;
esac

echo "Launched application with com.example.hello bundle identifier."
echo "Waiting for the application to terminate…"
case "$scenario" in
    exit0)
        echo "first line"
        sleep 1
        echo "second line" >&2
        result '{"exitCode":0,"wasCoreDumpCreated":false}'
        echo "The app terminated with the exit code 0."
        exit 0
        ;;
    exit3)
        echo "Ran 180 frames."
        result '{"exitCode":3,"wasCoreDumpCreated":false}'
        echo "The app terminated with the exit code 3."
        exit 3
        ;;
    console-only)
        echo "Ran 1 frames."
        echo "The app terminated with the exit code 1."
        exit 1
        ;;
    signal9)
        result '{"terminatingSignal":9,"wasCoreDumpCreated":false}'
        echo "App terminated due to signal 9."
        exit 1
        ;;
    refused)
        cat "$dir/launch-refused.console"
        exit 1
        ;;
    closed)
        # Closed from the app switcher while on screen; the console is built, not recorded.
        cat "$dir/launch-closed.console"
        result '{"exitCode":2,"wasCoreDumpCreated":false}'
        exit 2
        ;;
    screenshot)
        folder="/private/var/mobile/Containers/Data/Application/AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE/Library/Application Support/hello"
        echo "klyph: frame capture a.png saved to $folder/a.png"
        echo "klyph: frame capture shots/a.png saved to $folder/shots/a.png"
        result '{"exitCode":0,"wasCoreDumpCreated":false}'
        exit 0
        ;;
    screenshot-empty)
        echo "klyph: frame capture a.png saved to /var/mobile/Containers/Data/Application/AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE/Documents/a.png"
        result '{"exitCode":0,"wasCoreDumpCreated":false}'
        exit 0
        ;;
    no-screenshot)
        echo "Ran 5 frames."
        result '{"exitCode":2,"wasCoreDumpCreated":false}'
        exit 2
        ;;
    wait)
        # perl installs its handler even when SIGINT was ignored on entry, as it is for a child of
        # a Gradle started from a script or a background job; bash could not trap it then.
        echo $$ > "$dir/pid.txt"
        exec perl -e '
            $| = 1;
            my $json = shift;
            $SIG{INT} = sub {
                print "quit requested\n";
                open(my $file, ">", $json);
                print $file "{\"result\":{\"terminationResult\":{\"exitCode\":0}}}\n";
                close $file;
                exit 0;
            };
            print "ready\n";
            sleep 1 while 1;
        ' "$json"
        ;;
    stubborn)
        # Ignores SIGINT and SIGTERM, so only the kill ends it.
        echo $$ > "$dir/pid.txt"
        exec perl -e '$| = 1; $SIG{INT} = "IGNORE"; $SIG{TERM} = "IGNORE"; print "ready\n"; sleep 1 while 1;'
        ;;
esac
echo "Unknown scenario $scenario." >&2
exit 64
