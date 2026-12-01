// sonic123 web: where the page downloads game data from. Layout: <dataBase>s1/Data.rsdk and <dataBase>s2/Data.rsdk,
// relative to the page (absolute URLs work too). If the download fails, the player picks their own Data.rsdk.
// Override per visit with ?data=<base>. tools/build-web.sh writes this file (DATA_BASE env).
window.S123_WEB = { dataBase: "data/" };
