# UI smoke test

Runs the real page scripts in jsdom against scripted API responses (no browser needed).

    npm install jsdom --prefix /tmp/mixledger-jsdom
    NODE_PATH=/tmp/mixledger-jsdom/node_modules node ui-tests/smoke.js
