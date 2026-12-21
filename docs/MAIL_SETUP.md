# Mail setup (A-800, A-801)

Outbound mail (purchase orders, career-site acknowledgements, HR notices, alerts) is off until configured: `mail.enabled` defaults to false. No mail secret is ever stored in this repository or in the database; the password is a reference (`mail.smtp.password_ref`, default `env:SMTP_PASSWORD`) resolved from the secret store.

## Defaults shipped
| Item | Default |
|---|---|
| SMTP host / port / security | `smtp.office365.com` / 587 / STARTTLS |
| Daily cap | 500 messages, all kinds counted together |
| Body retention | 30 days (metadata stays with the document) |
| Reply-to | required (`mail.require_reply_to`, default true); blank, no-reply or placeholder reply-to is refused |
| Senders per kind | `purchaseorders@`, `careers@`, `hr@`, `alerts@` on the placeholder domain `configure-domain.invalid` |

The placeholder domain is not a real domain. The sender and reply-to checks refuse any address on it (and any `.invalid` address), so nothing is sent until the Admin sets the company's real mail domain (`<company-mail-domain>`) and mailboxes. Names and addresses in this guide are placeholders only.

## DNS checklist for `<company-mail-domain>`
- [ ] SPF: a single TXT record that authorises the chosen provider (for Microsoft 365, the provider's published include) and ends in `-all` or `~all` as the IT/Infra lead decides.
- [ ] DKIM: enable signing at the provider and publish both selector records; send a test and confirm `dkim=pass`.
- [ ] DMARC: TXT at `_dmarc.<company-mail-domain>` with `p=quarantine`, an aggregate report address (`rua=mailto:<dmarc-reports-mailbox>`), alignment at least relaxed. Move to `p=reject` only after reports show clean alignment.
- [ ] Reply-to mailboxes exist and are monitored (a person, not a no-reply).
- [ ] Test message to an external mailbox lands in the inbox, not spam; headers show SPF, DKIM and DMARC pass.
- [ ] Set `mail.enabled=true` last, after the checks above.

## Fallback provider
If the Microsoft 365 route is not available, use Amazon SES in `ap-south-1` through its SMTP interface: host `email-smtp.ap-south-1.amazonaws.com`, port 587, STARTTLS, SMTP credentials created in SES (never an IAM root key), the domain verified in SES with the same DKIM/SPF/DMARC records, and the SES sandbox lifted before the pilot. Only the host, port and password reference change; no code change.

## A-801 (note only)
No code now. The in-house relay is replaced by Angus Mail after gate G1 (first real build, A-11) is green. Until then SMTP above is the transport.
