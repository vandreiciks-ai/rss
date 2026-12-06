/** Footer with the privacy note, shared by the landing page and the FAQ page. */
export default function SiteFooter() {
  return (
    <footer className="app-footer landing-footer">
      <p className="privacy-note">
        Privacy: no accounts and no ads. If you add your own feeds, an anonymous cookie remembers this browser
        so we can show them to you. Your IP address is not saved; it is kept in memory for up to one hour only
        to limit abuse. Story images load from the publishers' sites and site icons from Google's icon service.
      </p>
    </footer>
  );
}
