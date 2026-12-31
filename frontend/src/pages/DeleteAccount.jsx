import React from "react";
import { Helmet } from "react-helmet-async";
import { Link } from "react-router-dom";
import { useTranslation } from "react-i18next";
import StaticLayout from "../components/StaticLayout";
import { canonicalFor } from "../i18n/canonical";

const EMAIL = "support@cauverystore.in";

// Public on purpose: Google Play links to this address from the app's listing, and it must work for
// someone who no longer has the app or can't sign in. It must keep matching what the server really
// does (AccountDeletionService) and the steps in the website profile and the app.
const DeleteAccount = () => {
  const { t } = useTranslation();
  const p = (key, opts) => t(`deleteAccountPage.${key}`, opts);

  return (
    <StaticLayout hero={{ title: p("title"), subtitle: p("intro") }}>
      <Helmet>
        <title>{`${p("title")} | Cauvery Store`}</title>
        <meta name="description" content={p("intro")} />
        <link rel="canonical" href={canonicalFor("/delete-account")} />
      </Helmet>

      <div className="static-section">
        <h2>{p("onWebsite")}</h2>
        <ol>
          <li>{p("web1", { tab: t("profile.preferences") })}</li>
          <li>{p("web2", { heading: t("profile.deleteAccount") })}</li>
          <li>{p("web3", { button: t("profile.deleteMyAccount") })}</li>
        </ol>
        <p><Link to="/profile?tab=preferences">{p("goToAccount")}</Link></p>
      </div>

      <div className="static-section">
        <h2>{p("inApp")}</h2>
        <ol>
          <li>{p("app1")}</li>
          <li>{p("app2")}</li>
        </ol>
      </div>

      <div className="static-section">
        <h2>{p("byEmail")}</h2>
        <p>{p("emailText")}</p>
        <p><a href={`mailto:${EMAIL}?subject=Delete%20my%20account`}>{EMAIL}</a></p>
      </div>

      <div className="static-section">
        <h2>{p("when")}</h2>
        <p>{p("whenText")}</p>
      </div>

      <div className="static-section">
        <h2>{p("removed")}</h2>
        <ul>
          {["removed1", "removed2", "removed3", "removed4"].map((k) => <li key={k}>{p(k)}</li>)}
        </ul>
      </div>

      <div className="static-section">
        <h2>{p("kept")}</h2>
        <ul>
          {["kept1", "kept2", "kept3"].map((k) => <li key={k}>{p(k)}</li>)}
        </ul>
        <p><Link to="/privacy-policy">{t("footer.privacy")}</Link></p>
      </div>
    </StaticLayout>
  );
};

export default DeleteAccount;
