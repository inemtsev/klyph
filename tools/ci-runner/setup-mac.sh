#!/usr/bin/env bash
# Prepares a Mac to run klyph's macOS CI job as a self-hosted GitHub runner. Xcode must already be
# installed from the App Store. Three commands, run in this order; each is safe to run again,
# because every step checks what is there first.
#
#   tools/ci-runner/setup-mac.sh admin <public-key-file>      # as an admin user
#   tools/ci-runner/setup-mac.sh runner <registration-token>  # as the account `ci`
#   tools/ci-runner/setup-mac.sh service                      # as an admin user
#
# `admin` and `service` run as an admin user, not with sudo: Homebrew refuses to install as root,
# and the script asks for the password itself where a step needs it.
#
# `admin`
#   - accepts the Xcode license and installs an iOS Simulator runtime,
#   - installs Homebrew, SDL3 and Java 21,
#   - keeps the Mac awake and restarts it after a power cut,
#   - creates the standard account `ci`, hidden from the login window, which the runner and every
#     build use, and lets the key in <public-key-file> log in to it over SSH,
#   - takes the group's and everyone else's access off the other home folders, so `ci` cannot
#     list them.
# The admin account gets no SSH key. Whoever holds the key reaches `ci` only, which cannot
# administer the Mac.
#
# `runner` downloads GitHub's runner into ~/actions-runner, checks its SHA-256 and registers it
# for the repository with the label klyph-mac, which .github/workflows/ci.yml asks for. The token
# comes from `gh api -X POST repos/<owner>/<repo>/actions/runners/registration-token` and lasts an
# hour. KLYPH_REPOSITORY=<owner>/<repo> registers it for another repository than inemtsev/klyph.
#
# `service` starts the runner at boot as `ci`, through a launchd daemon, and restarts it if it
# stops. A daemon runs outside any desktop session, so nothing it starts can open a window or
# draw, which is why CI takes its screenshot on GitHub's runner. The runner's own `svc.sh` is not
# used: it makes a login item, which would need `ci` logged in to the desktop after every boot.
set -euo pipefail

CI_USER="ci"
BREW="/opt/homebrew/bin/brew"
REPOSITORY="${KLYPH_REPOSITORY:-inemtsev/klyph}"
RUNNER_LABEL="klyph-mac"
# The runner updates itself after this; the version only decides what is downloaded first.
RUNNER_VERSION="2.339.1"
RUNNER_SHA256="7858ee3f0b31047857e4d2a5ab1858ac57dc585152033cc3c806434376826962"
RUNNER_DIR="/Users/$CI_USER/actions-runner"
SERVICE_LABEL="com.eventslooped.klyph.ci-runner"
SERVICE_PLIST="/Library/LaunchDaemons/$SERVICE_LABEL.plist"

usage() {
    cat >&2 <<EOF
Usage: $0 admin <public-key-file>
       $0 runner <registration-token>
       $0 service
EOF
    exit 2
}

require_admin_user() {
    [[ "$(id -u)" -ne 0 ]] ||
        { echo "Run this as an admin user without sudo; it asks for the password itself." >&2; exit 1; }
    id -Gn | tr ' ' '\n' | grep -qx admin ||
        { echo "The account $(id -un) is not an admin; run this as one that is." >&2; exit 1; }
}

step() {
    printf '\n== %s\n' "$1"
}

admin() {
    local key_file="$1"
    [[ -f "$key_file" ]] || { echo "No public key file at $key_file." >&2; exit 1; }
    [[ "$(uname -s)" == "Darwin" && "$(uname -m)" == "arm64" ]] ||
        { echo "This script is for a Mac with Apple silicon." >&2; exit 1; }
    require_admin_user

    step "Xcode"
    local developer_dir
    developer_dir="$(xcode-select -p 2>/dev/null || true)"
    if [[ "$developer_dir" != *Xcode*.app/Contents/Developer ]]; then
        [[ -d /Applications/Xcode.app ]] ||
            { echo "Install Xcode from the App Store first." >&2; exit 1; }
        sudo xcode-select -s /Applications/Xcode.app/Contents/Developer
    fi
    sudo xcodebuild -license accept
    sudo xcodebuild -runFirstLaunch
    xcodebuild -version

    step "iOS Simulator runtime (several GB on the first run)"
    if xcrun simctl list runtimes | grep -q "^iOS "; then
        echo "Already installed."
    else
        xcodebuild -downloadPlatform iOS
    fi

    step "Homebrew, SDL3 and Java 21"
    if [[ ! -x "$BREW" ]]; then
        NONINTERACTIVE=1 /bin/bash -c \
            "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"
    fi
    "$BREW" install sdl3
    "$BREW" install --cask temurin@21

    step "Stay awake, restart after a power cut"
    sudo pmset -a sleep 0 autorestart 1

    step "Account $CI_USER"
    if id "$CI_USER" >/dev/null 2>&1; then
        echo "Already there."
    else
        echo "Choose a password for the new account. Nothing uses it afterwards: SSH logs in by key."
        sudo sysadminctl -addUser "$CI_USER" -fullName "klyph CI" -password -
        sudo createhomedir -c -u "$CI_USER" >/dev/null
    fi
    # Keeps the account off the login window, where the family would otherwise see it.
    sudo dscl . create "/Users/$CI_USER" IsHidden 1

    step "Close the other home folders to $CI_USER"
    # macOS makes a home folder readable by the staff group, which every account is in, so the
    # new account could list the others. Their owners keep full access.
    local home
    for home in /Users/*; do
        case "$(basename "$home")" in
            "$CI_USER" | Shared | Guest) continue ;;
        esac
        [[ -d "$home" ]] && sudo chmod go-rwx "$home"
    done

    step "SSH key for $CI_USER"
    # Remote Login set to "Only these users" admits the members of this group.
    sudo dseditgroup -o edit -a "$CI_USER" -t user com.apple.access_ssh
    sudo -u "$CI_USER" mkdir -p -m 700 "/Users/$CI_USER/.ssh"
    sudo -u "$CI_USER" tee "/Users/$CI_USER/.ssh/authorized_keys" <"$key_file" >/dev/null
    sudo chmod 600 "/Users/$CI_USER/.ssh/authorized_keys"

    step "Done"
    echo "From the other machine: ssh $CI_USER@$(scutil --get LocalHostName).local"
}

runner() {
    local token="$1"
    [[ "$(id -un)" == "$CI_USER" ]] ||
        { echo "Run this as the account $CI_USER, which owns the runner." >&2; exit 1; }

    step "Download the runner $RUNNER_VERSION"
    if [[ -x "$RUNNER_DIR/config.sh" ]]; then
        echo "Already in $RUNNER_DIR."
    else
        local archive="actions-runner-osx-arm64-$RUNNER_VERSION.tar.gz"
        mkdir -p "$RUNNER_DIR"
        cd "$RUNNER_DIR"
        curl -fsSL -o "$archive" \
            "https://github.com/actions/runner/releases/download/v$RUNNER_VERSION/$archive"
        echo "$RUNNER_SHA256  $archive" | shasum -a 256 -c -
        tar xzf "$archive"
        rm "$archive"
    fi

    step "Register for $REPOSITORY"
    cd "$RUNNER_DIR"
    if [[ -f .runner ]]; then
        echo "Already registered. To register again, run ./config.sh remove in $RUNNER_DIR first."
    else
        # The name shows in the public job logs, so it says nothing about the Mac or its owner.
        ./config.sh --unattended --url "https://github.com/$REPOSITORY" --token "$token" \
            --name "$RUNNER_LABEL-1" --labels "$RUNNER_LABEL" --replace
    fi

    step "Done"
    echo "Now run, as an admin user: $0 service"
}

service() {
    require_admin_user
    [[ -f "$RUNNER_DIR/.runner" ]] || sudo test -f "$RUNNER_DIR/.runner" ||
        { echo "No registered runner in $RUNNER_DIR; run '$0 runner <registration-token>' as $CI_USER first." >&2; exit 1; }

    step "Install $SERVICE_PLIST"
    sudo tee "$SERVICE_PLIST" >/dev/null <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>$SERVICE_LABEL</string>
    <key>UserName</key>
    <string>$CI_USER</string>
    <key>WorkingDirectory</key>
    <string>$RUNNER_DIR</string>
    <key>ProgramArguments</key>
    <array>
        <string>$RUNNER_DIR/run.sh</string>
    </array>
    <key>EnvironmentVariables</key>
    <dict>
        <key>HOME</key>
        <string>/Users/$CI_USER</string>
        <key>USER</key>
        <string>$CI_USER</string>
        <key>PATH</key>
        <string>/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin</string>
        <key>LANG</key>
        <string>en_US.UTF-8</string>
    </dict>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <true/>
    <key>StandardOutPath</key>
    <string>$RUNNER_DIR/service.out.log</string>
    <key>StandardErrorPath</key>
    <string>$RUNNER_DIR/service.err.log</string>
</dict>
</plist>
EOF
    sudo chown root:wheel "$SERVICE_PLIST"
    sudo chmod 644 "$SERVICE_PLIST"

    step "Start the runner"
    sudo launchctl bootout "system/$SERVICE_LABEL" 2>/dev/null || true
    sudo launchctl bootstrap system "$SERVICE_PLIST"
    sleep 5
    if pgrep -u "$CI_USER" -f "Runner.Listener" >/dev/null; then
        echo "The runner is running as $CI_USER and starts again at every boot."
    else
        echo "The runner did not start; see $RUNNER_DIR/service.err.log." >&2
        exit 1
    fi
}

[[ $# -ge 1 ]] || usage
case "$1" in
    admin) [[ $# -eq 2 ]] || usage; admin "$2" ;;
    runner) [[ $# -eq 2 ]] || usage; runner "$2" ;;
    service) [[ $# -eq 1 ]] || usage; service ;;
    *) usage ;;
esac
