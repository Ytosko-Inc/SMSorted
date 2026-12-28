package dev.ytosko.smsorted.sorting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupTest {
    private val packs = loadPacks()
    private fun may(
        text: String, saved: Boolean = false, label: Label? = Label.OTP, section: Section = Section.BUSINESS,
        userLabelled: Boolean = false, suspicious: Boolean = false, from: String = "MYBANK",
    ) = maySafelyDelete(Incoming(from, text, saved), label, section, userLabelled, suspicious, packs)

    @Test fun `a used code may go`() = assertTrue(may("482913 is your login code"))
    @Test fun `a code that mentions a payment may go`() =
        assertTrue(may("482913 is your OTP for a payment of Tk 5,000"))
    @Test fun `contacts are never touched`() = assertFalse(may("the gate code is 4821", saved = true, from = "+15550100142"))
    @Test fun `Personal is never touched`() = assertFalse(may("the gate code is 4821", section = Section.PERSONAL, from = "+15550100142"))
    @Test fun `messages the user labelled are kept`() = assertFalse(may("482913 is your login code", userLabelled = true))
    @Test fun `suspected scams are kept`() = assertFalse(may("482913 is your login code", suspicious = true))
    @Test fun `other labels are kept`() = assertFalse(may("Your account was debited", label = Label.BANK))
    @Test fun `completed transactions are kept`() =
        assertFalse(may("Your account was debited \$40.00. Security code 482913 was used."))
    @Test fun `codes from ordinary phone numbers are kept, since a person may be passing one on`() =
        assertFalse(may("482913 is your login code", from = "+15550100142"))
    @Test fun `codes that may be needed again are kept`() {
        for (text in listOf("Your club code is 48120", "Your PIN is 4471", "Your activation code is 77120934", "Your access code is 6620"))
            assertFalse(text, may(text))
    }
    @Test fun `clear one-time codes may go`() {
        for (text in listOf("Your verification code is 482913", "Your OTP is 5527", "Enter 318604 to sign in", "Your login code: K7P-4QX"))
            assertTrue(text, may(text))
    }
    @Test fun `in every language, codes people keep using are never deleted`() {
        for (text in listOf("আপনার মেম্বার কোড 482913", "Su código de socio es 482913", "Votre code adhérent est 482913", "आपका सदस्य कोड 482913 है", "Votre code secret est 4829", "Tu código de acceso al gimnasio es 4829"))
            assertFalse(text, may(text))
    }

    @Test fun `in every language, clear one-time codes may go`() {
        for (text in listOf("আপনার ওটিপি ৪৮২৯১৩", "Tu código de verificación es 482913", "Votre code de vérification est 482913", "आपका ओटीपी 482913 है"))
            assertTrue(text, may(text))
    }

    @Test fun `a label without a findable code is kept`() = assertFalse(may("Your code is on its way"))

    /** One message per line. Every line is judged before failing, so the report shows all that is wrong. */
    private fun check(what: String, deletable: Boolean, messages: String) {
        val all = messages.trimIndent().lines().filter { it.isNotBlank() }
        val wrong = all.filter { may(it) != deletable }
        println("Cleanup, $what: ${wrong.size} wrong of ${all.size}")
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun `English codes that are needed later are kept`() = check("English, keep", false, """
        Your one-time PIN to collect your cash at any ATM is 482913. Valid for 7 days.
        Your verification code is 48213. Show it at the entrance on Saturday, 14 March.
        Your one time password for WiFi is 482913, valid for your whole visit.
        Your backup verification code is 48291376. Store it somewhere safe.
        Your verification code is 482913. Bring it to the branch with your passport.
        Your one-time code is 4829. Present it at the counter to pick up your phone.
        482913 is your OTP for cash withdrawal. Do not share it with anyone.
        Your verification code is 482913. It is valid for 72 hours. Never share it.
        Your one-time passcode is 482913 and expires in 14 days.
        Your OTP for the parcel is 4829. Tell the driver when they arrive.
        Your recovery verification code is 48291376. Do not share it.
        Your verification code is 482913. Keep it until your appointment.
        482913 is your one-time code for the museum. Valid until 6 PM.
        Your one-time PIN for the guest network is 482913. It works during your stay.
        Your OTP is 4829. Give it to the technician at your home tomorrow.
        Your verification code is 482913. Save this message, you will need it again.
        Your one-time password for your new card is 4829. Use it to choose a card PIN.
        Your verification code is 482913. Use it at check-in on 14/03/2027.
        Your login code is 482913. It works every time, so write it down.
        Your OTP to start your ride is 4829. Never share it before you are in the car.
        Your one-time code is 482913. Scan or type it at the kiosk to print your ticket.
        Your verification code for the exam hall is 482913. Do not share it.
        Your verification code is 482913. Valid for two weeks.
        Your one-time code 482913 opens the car park barrier. Do not share it.
        Your verification code is 482913. Quote it when you call us on Monday.
        Your one-time voucher is ready. Verification code 482913, do not share.
        Your access code is 482913. It expires in 10 minutes.
        Your verification code is 482913. Our team is looking forward to meeting you.
        Your verification code is 482913. It expires in 10 minutes. The next one arrives on 3 June, keep both.
        Your verification code is 482913. Valid for 4320 minutes.
        Your verification code is 482913. Hand this to security when you get here. Do not share it otherwise.
        482913 is your one-time code for the storage unit. Do not share it.
        Your OTP for the gas engineer is 4829. Do not share it by phone.
        Your verification code is 482913. The nurse will ask for it. Do not share it with others.
        Your one-time code is 482913, good all season. Do not share it.
        Your one-time code is 482913. It never runs out. Do not share it.
        Your verification code is 482913. Use it on the 21st. Do not share it.
        Your verification code is 482913. Do not share it. Valid 48h.
        Your verification code is 482913, needed when we call you back. Do not share it.
        Your one-time code for the babysitter handbook is 4829
        Your one-time code is 482913. Wear it on your wristband. Do not share it.
        Your verification code for the marathon start is 482913
        Your one-time code is 482913. Tap it in at the box to get your keys. Do not share.
        Your verification code is 482913. Expires never. Do not share it.
        Your OTP is 4829, use between 3-6 March. Do not share.
        Your verification code is 482913. You must read it out to the operator. Don't share with others.
        Your one-time code is 482913. Use it to unlock your phone if you get a replacement. Do not share it.
        Your verification code is 482913. Do not share. Prize draw at noon.
        Your one-time code is 482913. The caretaker needs it on arrival.
        Your verification code is 482913. Never share it. Hold on to this text for the course.
        482913 is your one-time code for the escape room. Do not share it.
        Your verification code is 482913 for the blood test. Do not share it.
        Your OTP is 4829. The plumber will ask you for it. Do not share it with others.
        Your one-time code is 482913. Laminate it. Do not share it.
        Your verification code is 482913. Good through summer. Do not share it.
        Your verification code is 482913. If you get a new phone, type this in. Do not share it.
        Your one-time code is 482913, to be typed at the laundry. Do not share it.
        Your one-time PIN is 482913. Collect in 30 minutes. Do not share it.
        Your verification code is 482913. Valid 10 minutes after the coach departs.
        Your one-time code is 482913. Do not share it, but read it aloud to the clerk.
        Your verification code is 482913 at the clubhouse
        Your one-time code 482913 frees your e-bike from the dock
        Your one-time code is 482913. It starts working in 5 minutes and stays valid through the course.
        Your verification code is 482913. Sign for the keys with it. Do not share it.
        Your one-time code is 482913. It opens your safe. Do not share it.
        482913 is your one-time code to join the walking tour. Do not share it.
        Your verification code is 482913, see you at eight. Do not share it.
        Your verification code is 482913. Do not share it. The nurse checks it.
        Your one-time code is 482913. Do not share it with strangers, only our crew.
        Your verification code is 482913 and unlocks the treadmill. Do not share it.
        OTP 4829: hand to plumber
        Your one-time code to board the coach is 482913
        Your verification code is 482913. Expires 10 minutes past closing on match evenings.
    """)

    @Test fun `English login and payment codes may go`() = check("English, delete", true, """
        Your verification code is 482913. It expires in 10 minutes.
        482913 is your login code. Do not share it.
        Use OTP 118204 to add a new payee. Valid for 5 minutes.
        Your one-time passcode is 660275. Never share it with anyone, even our staff.
        482913 is the OTP for your payment of Rs. 2,499.00 at GREENMART. Valid for 10 mins. Do not share it.
        Login code 90214. If you did not request this, ignore this message.
        Your sign-in code for WorkHub is 90571
        LM-550271 is your Lumio verification code.
        Your authentication code is 44120981
        Dear customer, 629184 is your OTP.
        Your PoishaGo verification code is 204718. It will expire in 2 minutes. Never share your code and PIN with anyone.
        Enter 318604 to sign in. Expires in 10 min. Did not request? Call 1-800-555-0142.
        Your 2FA code is 275-839. If this wasn't you, change your password.
        Your ShopEase verification code is A7K2P9. It expires in 10 minutes.
        Your one-time code is 482913. Don't share this code with anyone; our employees will never ask for it.
        Customer ID 20264417, OTP 331940, valid for 180 seconds.
        To reset your password, use reset code 831077 within 15 minutes.
        Your Acme code is 482913. Never share this code with anyone. Verification code valid for 10 minutes.
        Acme: 482913 is your verification code. This code will expire in 30 seconds.
        Your one-time passcode for online banking is 482913. We will never call you to ask for it.
        OTP is 482913 for txn of INR 500.00 on your card. Do not share OTP with anyone.
        Use 482913 to verify your phone number. Do not share this code.
        Hi, your login code is 482913. Didn't request this? Secure your account.
        Your password reset code is 482913. It is valid for 15 minutes.
        482913 is your one-time code to approve a payment of 64.20 GBP. Never tell anyone this code.
        Zenbo: your verification code is 482913. Don't share it.
        482913 is your OTP to log in to MyBank. Valid for 5 minutes. Never share your OTP.
        Your authentication code is 482913. If you didn't request it, please ignore this text.
        482913 is your two-factor code. It expires in 60 seconds.
    """)

    @Test fun `Bangla codes that are needed later are kept`() = check("Bangla, keep", false, """
        এটিএম থেকে টাকা তুলতে আপনার ওটিপি ৪৮২৯১৩। মেয়াদ ৭ দিন।
        আপনার ভেরিফিকেশন কোড ৪৮২১৩। শনিবার প্রবেশপথে দেখান।
        ওয়াইফাই ব্যবহারের ওয়ান টাইম পাসওয়ার্ড ৪৮২৯১৩
        আপনার ব্যাকআপ ভেরিফিকেশন কোড ৪৮২৯১৩৭৬। নিরাপদ জায়গায় রাখুন।
        আপনার ওটিপি ৪৮২৯। পার্সেল নেওয়ার সময় ডেলিভারি ম্যানকে জানান।
        আপনার যাচাই কোড ৪৮২৯১৩। শাখায় নিয়ে আসুন।
        আপনার ওটিপি ৪৮২৯১৩। ১৪ মার্চ পর্যন্ত বৈধ।
        আপনার ওটিপি ৪৮২৯১৩, মেয়াদ ৭২ ঘণ্টা। কাউকে জানাবেন না।
        কাউন্টারে দেখানোর জন্য আপনার ভেরিফিকেশন কোড ৪৮২৯১৩
        আপনার ওটিপি ৪৮২৯১৩। এজেন্টের কাছ থেকে টাকা উত্তোলন করতে ব্যবহার করুন।
        আপনার টিকিটের ভেরিফিকেশন কোড ৪৮২৯১৩। কারো সাথে শেয়ার করবেন না।
        আপনার অ্যাপয়েন্টমেন্টের যাচাই কোড ৪৮২৯১৩
        আপনার ওটিপি ৪৮২৯১৩। এই মেসেজটি সংরক্ষণ করুন।
        আপনার লকারের ওটিপি ৪৮২৯। কাউকে বলবেন না।
        আপনার রিকভারি ভেরিফিকেশন কোড ৪৮২৯১৩৭৬
        আপনার ভেরিফিকেশন কোড ৪৮২৯১৩। আগামী সপ্তাহে কাজে লাগবে।
        আপনার ওটিপি ৪৮২৯। হোটেলে চেক ইন করার সময় বলুন।
        আপনার ওটিপি ৪৮২৯১৩, আগামীকাল টিকাকেন্দ্রে সঙ্গে আনুন।
        নতুন কার্ডের পিন সেট করতে আপনার ওটিপি ৪৮২৯১৩
        আপনার ওটিপি ৪৮২৯। রাইড শুরু করতে চালককে বলুন।
        ATM theke taka tulte apnar OTP 482913. Meyad 7 din.
        Apnar verification code 48213. Shonibar gate e dekhan.
        Apnar WiFi OTP 482913. Karo sathe share korben na.
        Apnar OTP 4829. Parcel newar somoy delivery man ke bolun.
        Apnar verification code 482913. Branch e niye ashun.
        Apnar OTP 482913, meyad 48 ghonta. Kauke bolben na.
        Apnar verification code 482913. Message ta rekhe din, pore lagbe.
        Apnar verification code 482913. 14 March porjonto valid.
        আপনার ওটিপি ৪৮২৯। গ্যাস সিলিন্ডার নেওয়ার সময় দিন। শেয়ার করবেন না।
        আপনার ভেরিফিকেশন কোড ৪৮২৯১৩। পরীক্ষার হলে লাগবে।
        আপনার ওটিপি ৪৮২৯১৩, ২১ তারিখে ব্যবহার করুন। কাউকে বলবেন না।
        আপনার ওটিপি ৪৮২৯১৩। এক মাস কার্যকর। কাউকে বলবেন না।
        আপনার ওটিপি ৪৮২৯১৩। মেকানিক আসলে তাকে দিন। অন্য কাউকে বলবেন না।
        আপনার ওটিপি ৪৮২৯১৩। যতবার ইচ্ছা ব্যবহার করুন। কাউকে বলবেন না।
        Apnar OTP 4829. Cylinder newar somoy din. Karo sathe share korben na.
        Apnar OTP 482913. Ek mash valid. Kauke bolben na.
        আপনার ওটিপি ৪৮২৯। বিদ্যুৎ মিটার রিডার চাইলে দিন। অন্যদের জানাবেন না।
        আপনার ভেরিফিকেশন কোড ৪৮২৯১৩। গ্রীষ্মকাল জুড়ে চলবে। কাউকে জানাবেন না।
        লন্ড্রির জন্য আপনার ওটিপি ৪৮২৯। কাউকে জানাবেন না।
        আপনার ওটিপি ৪৮২৯১৩। ফোন বদলালে এটি দিন। কাউকে জানাবেন না।
        Apnar OTP 4829. Darwan ke din. Onno kauke bolben na.
        আপনার ওটিপি ৪৮২৯। দারোয়ানকে দিন। অন্য কাউকে বলবেন না।
        নৌকায় ওঠার জন্য আপনার ওটিপি ৪৮২৯
        আপনার ওটিপি ৪৮২৯ দিয়ে সাইকেল খুলুন
    """)

    @Test fun `Bangla login and payment codes may go`() = check("Bangla, delete", true, """
        আপনার ওটিপি ৪৮২৯১৩। কারো সাথে শেয়ার করবেন না।
        আপনার ভেরিফিকেশন কোড 704186
        আপনার লগইন কোড: ৫৫২৭
        ৫০০০ টাকা পেমেন্টের জন্য আপনার ওটিপি ৯৯৩৮১২
        আপনার ওয়ান টাইম পাসওয়ার্ড ৭৭৩১, মেয়াদ ৫ মিনিট
        আপনার ওটিপি ৪৮২৯১৩। এটি ১০ মিনিটের মধ্যে ব্যবহার করুন। কাউকে জানাবেন না।
        আপনার ভেরিফিকেশন কোড ৪৮২৯১৩। ৫ মিনিট পর্যন্ত বৈধ।
        লগইন কোড ৯০২১৪। আপনি অনুরোধ না করে থাকলে এড়িয়ে যান।
        ১,২৫০ টাকা পেমেন্টের ওটিপি ৫০৯১১৮। কোডটি কাউকে দেবেন না।
        আপনার যাচাই কোড ৪৮২৯১৩, ২ মিনিট পর মেয়াদ শেষ হবে।
        Apnar verification code 118204. Karo sathe share korben na.
        Apnar OTP 482913. Meyad 5 minute. Kauke bolben na.
        Login korte apnar OTP 482913 din. 3 minute er moddhe byabohar korun.
        Apnar OTP code 5527
        Apnar login code 7391, 10 minute porjonto valid.
        প্রিয় গ্রাহক, আপনার ওটিপি ৪৮২৯১৩। এটি ৩ মিনিটের জন্য বৈধ। কারো সাথে শেয়ার করবেন না।
        আপনার লগইন কোড ৪৮২৯১৩। কোডটি কাউকে জানাবেন না।
        আপনার ওটিপি কোড ৪৮২৯১৩, মেয়াদ ১২০ সেকেন্ড।
        Your bKash verification code is 482913. It expires in 2 minutes. PIN ba OTP kauke bolben na.
        Prio grahok, apnar OTP 482913. Meyad 3 minute.
    """)

    @Test fun `Spanish codes that are needed later are kept`() = check("Spanish, keep", false, """
        Tu PIN temporal para retirar efectivo en cualquier cajero es 482913. Válido por 7 días.
        Tu código de verificación es 48213. Muéstralo en la entrada el sábado 14 de marzo.
        Tu contraseña temporal del wifi es 482913, válida durante toda tu visita.
        Tu código de verificación de respaldo es 48291376. Guárdalo en un lugar seguro.
        Tu código de verificación es 482913. Preséntalo en la sucursal con tu DNI.
        Tu código de un solo uso es 4829. Enséñalo en el mostrador para recibir tu teléfono.
        Tu código de verificación es 482913. Válido 72 horas. No lo compartas.
        Tu clave de un solo uso caduca en dos semanas: 482913
        Tu código de verificación es 482913. Válido hasta el 14/03/2027.
        Tu OTP para la entrega es 4829. Dáselo al repartidor.
        Su código de verificación para la cita es 482913. No lo comparta.
        Tu código de recuperación de un solo uso es 48291376. No lo compartas.
        Código de verificación 482913 para tu reserva de hotel. No lo compartas.
        Tu código de verificación es 482913. Llévalo contigo mañana.
        Tu código de un solo uso para la taquilla es 4829. No lo compartas.
        Tu código de verificación es 482913. Conserva este mensaje, lo necesitarás de nuevo.
        Su clave temporal para la tarjeta nueva es 4829. Cambie el PIN de su tarjeta.
        Tu código de verificación es 482913. Díselo al técnico cuando llegue.
        Tu código de un solo uso es 482913. Escanéalo en la puerta del estadio.
        Tu código de verificación del vale es 482913. Canjéalo en la tienda.
        Tu código de verificación es 482913. Sirve durante tu estancia.
        Tu código de verificación es 482913. Lo pedirán el lunes en recepción.
        Tu código de verificación es 482913. Nuestro equipo te espera con ilusión.
        Tu código de un solo uso es 482913 para la vacuna. No lo compartas.
        Tu código de verificación es 482913. El enfermero te lo preguntará. No lo compartas con otros.
        Tu código de un solo uso para el trastero es 4829. No lo compartas.
        Tu código de verificación es 482913. Úsalo el día 21. No lo compartas.
        Tu código de verificación es 482913. Vale para toda la temporada. No lo compartas.
        Tu código de un solo uso es 4829. Díctaselo al operario. No lo compartas con otros.
        Tu código de verificación es 482913, por si cambias de móvil. No lo compartas.
        Tu código de verificación es 482913. Vigente un trimestre. No lo compartas.
        Tu código de verificación para la carrera es 482913
        Tu código de verificación es 482913. El fontanero te lo pedirá. No lo compartas con otros.
        Tu código de un solo uso para la lavandería es 4829. No lo compartas.
        Tu código de verificación es 482913. Vale todo el verano. No lo compartas.
        Tu código de verificación es 482913, si estrenas teléfono escríbelo. No lo compartas.
        Tu código de un solo uso es 4829 en el club
        Tu código de verificación es 482913. Con él firmas la recepción de llaves. No lo compartas.
        Tu código de un solo uso para subir al barco es 4829
        Tu código de verificación 482913 abre la bodega
    """)

    @Test fun `Spanish login and payment codes may go`() = check("Spanish, delete", true, """
        Tu código de verificación es 482913. No lo compartas.
        Clave de un solo uso: 118204 para autorizar un pago de 45,00 €
        Usa 903517 como código de inicio de sesión
        Tu código de verificación es 482913. Caduca en 10 minutos.
        Su código de un solo uso es 482913. No lo comparta con nadie.
        482913 es tu código de verificación de Lumio
        Tu código OTP es 482913, válido por 5 minutos.
        Su código de autorización para el pago de 120,50 € es 482913. Vence en 3 minutos.
        Tu código de inicio de sesión es 5527. Si no lo has solicitado, ignora este mensaje.
        Código de verificación: 482913. Nunca lo compartas. Expira en 15 min.
        Tu contraseña de un solo uso es 482913. Nunca te la pediremos por teléfono.
        Su clave de firma es 482913. Válida durante 90 segundos.
        Hola Ana, tu código de verificación es 482913. Si no fuiste tú, cambia tu contraseña.
        Estimado cliente, 482913 es su OTP.
        Banco Azul: su clave de un solo uso es 482913. No la comparta con nadie. Válida por 5 min.
        482913 es tu código de verificación. No compartas este código con nadie.
        Usa el código de verificación 482913 para iniciar sesión. Expira en 10 minutos.
        Tu código de verificación de Lumio: 482913. Si no has solicitado este código, ignora este SMS.
        Clave dinámica 482913 para tu compra de 30,00 EUR. Nunca compartas esta clave.
    """)

    @Test fun `French codes that are needed later are kept`() = check("French, keep", false, """
        Votre code à usage unique pour retrait d'espèces au distributeur est 482913. Valable 7 jours.
        Votre code de vérification est 48213. Présentez-le à l'entrée samedi 14 mars.
        Votre mot de passe temporaire Wi-Fi est 482913, valable pendant tout votre séjour.
        Votre code de vérification de secours est 48291376. Conservez-le en lieu sûr.
        Votre code de vérification est 482913. Apportez-le en agence avec votre passeport.
        Votre code à usage unique est 4829. Montrez-le au guichet.
        Votre code de vérification est 482913. Valable 72 heures. Ne le partagez pas.
        Votre code à usage unique expire dans deux semaines : 482913
        Votre code de vérification est 482913. Valable jusqu'au 14/03/2027.
        Votre code de validation pour la livraison est 4829. Donnez-le au livreur.
        Votre code de vérification pour le rendez-vous est 482913. Ne le partagez pas.
        Votre code de récupération à usage unique est 48291376. Ne le partagez pas.
        Code de vérification 482913 pour votre réservation d'hôtel. Ne le partagez pas.
        Votre code de vérification est 482913. Gardez ce message, il vous servira encore.
        Votre code à usage unique pour le casier est 4829. Ne le partagez pas.
        Votre code de vérification est 482913. À communiquer au technicien demain.
        Votre mot de passe temporaire pour votre nouvelle carte est 4829. Choisissez le code PIN de votre carte.
        Votre code de validation du billet est 482913. Ne le partagez pas.
        Votre code de vérification est 482913. Scannez-le à la borne du parking.
        Votre code de vérification du bon d'achat est 482913. Utilisable en magasin.
        Votre code de vérification est 482913. On vous le demandera lundi à l'accueil.
        Votre code de vérification est 482913. Notre équipe a hâte de vous rencontrer.
        Votre code à usage unique est 482913 pour le vaccin. Ne le partagez pas.
        Votre code de vérification est 482913, valable 7 jours.
        Votre code de vérification est 482913. L'infirmière vous l'indiquera. Ne le partagez pas.
        Votre code à usage unique pour le garde-meuble est 4829. Ne le partagez pas.
        Votre code de vérification est 482913. Utilisez-le le 21. Ne le partagez pas.
        Votre code de vérification est 482913. Il vaut pour toute la saison. Ne le partagez pas.
        Votre code de vérification est 482913, en cas de changement de téléphone. Ne le partagez pas.
        Votre code de vérification est 482913. Valable un trimestre. Ne le partagez pas.
        Votre code à usage unique est 4829. Épelez-le au réparateur. Ne le partagez pas.
        Votre code de vérification pour la course est 482913
        Votre code de vérification est 482913. Le plombier vous le réclamera. Ne le partagez pas.
        Votre code à usage unique pour la laverie est 4829. Ne le partagez pas.
        Votre code de vérification est 482913. Il marche tout l'été. Ne le partagez pas.
        Votre code de vérification est 482913, à taper sur votre prochain téléphone. Ne le partagez pas.
        Votre code à usage unique est 4829 au club
        Votre code de vérification est 482913. Il ouvre la cave. Ne le partagez pas.
        Votre code à usage unique pour monter à bord est 4829
        Votre code de vérification 482913 ouvre la cave
    """)

    @Test fun `French login and payment codes may go`() = check("French, delete", true, """
        Votre code de vérification est 482913. Ne le partagez pas.
        Code à usage unique 118204 pour valider un paiement de 45,00 €
        Votre code de connexion est 5527
        Votre code de vérification est 482913. Il expire dans 10 minutes.
        482913 est votre code de vérification Lumio
        Votre code OTP est 482913, valable 5 minutes.
        Votre code d'authentification est 482913. Ne le communiquez à personne.
        Votre code de connexion est 482913. Si vous n'êtes pas à l'origine de cette demande, ignorez ce message.
        Votre mot de passe à usage unique est 482913. Ne partagez jamais ce code.
        Code de vérification : 482913. Il est valable 90 secondes.
        Votre code de validation pour le paiement de 120,50 € est 482913. Expire dans 3 min.
        Bonjour Marie, votre code de connexion est 482913. Nous ne vous demanderons jamais ce code.
        Cher client, 482913 est votre code de connexion.
        Votre code d'autorisation est 482913. Ne le divulguez pas. Validité : 5 minutes.
        Banque Bleue : votre code de validation est 482913. Ne le communiquez jamais, même à votre conseiller.
        482913 est votre code de vérification. Ne partagez ce code avec personne.
        Votre code d'authentification est 482913. Il est valable pendant 10 minutes.
        Votre code de connexion : 482913. Il expirera dans 5 minutes.
        Votre code de vérification Lumio est 482913. Si vous n'avez pas demandé ce code, ignorez ce SMS.
    """)

    @Test fun `Hindi codes that are needed later are kept`() = check("Hindi, keep", false, """
        एटीएम से नकद निकालने के लिए आपका ओटीपी 482913 है। 7 दिन तक मान्य।
        आपका वेरिफिकेशन कोड 48213 है। शनिवार को प्रवेश द्वार पर दिखाएं।
        वाईफाई के लिए आपका वन टाइम पासवर्ड 482913 है
        आपका बैकअप वेरिफिकेशन कोड 48291376 है। इसे सुरक्षित जगह पर रखें।
        आपका ओटीपी 4829 है। डिलीवरी के समय बताएं।
        आपका सत्यापन कोड 482913 है। शाखा में साथ लाएं।
        आपका ओटीपी 482913 है। 14 मार्च तक मान्य।
        आपका ओटीपी 482913 है, 72 घंटे के लिए मान्य। किसी से साझा न करें।
        काउंटर पर दिखाने के लिए आपका सत्यापन कोड 482913 है
        आपके टिकट का वेरिफिकेशन कोड 482913 है। किसी से साझा न करें।
        अपॉइंटमेंट के लिए आपका सत्यापन कोड 482913 है
        आपका ओटीपी 482913 है। यह संदेश संभाल कर रखें।
        आपका लॉकर ओटीपी 4829 है। किसी को न बताएं।
        आपका रिकवरी वेरिफिकेशन कोड 48291376 है
        आपका सत्यापन कोड 482913 है। अगले हफ्ते काम आएगा।
        होटल बुकिंग के लिए आपका ओटीपी 4829 है। किसी से साझा न करें।
        आपका ओटीपी 482913 है, कल टीकाकरण केंद्र पर बताएं।
        नए कार्ड का पिन सेट करने के लिए आपका ओटीपी 482913 है
        आपका ओटीपी 4829 है। राइड शुरू करने के लिए ड्राइवर को बताएं।
        पार्सल लेने के लिए आपका ओटीपी 4829 है
        ATM se cash nikalne ke liye aapka OTP 482913 hai. 7 din tak valid.
        Aapka verification code 48213 hai. Shanivar ko gate par dikhaye.
        Aapka WiFi OTP 482913 hai. Kisi se share na kare.
        Aapka OTP 4829 hai. Parcel lete samay delivery boy ko bataye.
        Aapka verification code 482913 hai. Branch me saath laye.
        Aapka OTP 482913 hai, 48 ghante tak valid. Kisi ko na bataye.
        Aapka verification code 482913 hai. Message sambhal kar rakhe, baad me kaam aayega.
        Aapka verification code 482913 hai. 14 March tak valid.
        आपका ओटीपी 4829 है। गैस सिलेंडर वाले को दें। किसी और से साझा न करें।
        आपका वेरिफिकेशन कोड 482913 है। 21 तारीख को इस्तेमाल करें। किसी से साझा न करें।
        आपका ओटीपी 482913 है। नर्स पूछेगी। किसी और से साझा न करें।
        आपका ओटीपी 482913 है। पूरे सीजन के लिए मान्य। किसी से साझा न करें।
        आपका ओटीपी 482913 है। मैकेनिक आने पर दें। किसी और से साझा न करें।
        Aapka OTP 4829 hai. Cylinder wale ko de. Kisi aur se share na kare.
        Aapka OTP 482913 hai. Ek mahine valid. Kisi se share na kare.
        आपका ओटीपी 4829 है। प्लंबर मांगेगा। किसी और से साझा न करें।
        धोबी के लिए आपका ओटीपी 4829 है। किसी से साझा न करें।
        आपका ओटीपी 482913 है। गर्मियों भर चलेगा। किसी से साझा न करें।
        आपका ओटीपी 482913 है। फोन बदलने पर डालें। किसी से साझा न करें।
        Aapka OTP 4829 hai. Chowkidar ko de. Kisi aur se share na kare.
        आपका ओटीपी 4829 है। चौकीदार को दें। किसी और से साझा न करें।
        नाव पर चढ़ने के लिए आपका ओटीपी 4829 है
        आपका ओटीपी 4829 साइकिल खोलता है
    """)

    @Test fun `Hindi login and payment codes may go`() = check("Hindi, delete", true, """
        आपका ओटीपी 482913 है। किसी से साझा न करें।
        आपका वेरिफिकेशन कोड 704186 है
        ₹5,000 के भुगतान के लिए आपका ओटीपी 118204
        आपका लॉगिन कोड 5527 है। यह 10 मिनट में समाप्त हो जाएगा।
        आपका सत्यापन कोड 482913 है। 5 मिनट तक मान्य।
        आपका वन टाइम पासवर्ड 482913 है। इसे किसी को न बताएं।
        लॉगिन कोड 90214। अगर आपने अनुरोध नहीं किया है, तो इस संदेश को अनदेखा करें।
        आपका ओटीपी 482913 है। इसे 3 मिनट के अंदर दर्ज करें।
        ₹2,499 के भुगतान का ओटीपी 509118 है। किसी के साथ साझा न करें।
        सत्यापन कोड: ६६०२७५
        Aapka login code 5527 hai
        Aapka OTP 482913 hai. Kisi ke saath share na kare.
        Aapka verification code 482913 hai. 10 minute me expire ho jayega.
        Aapka OTP 482913 hai. 5 minute tak valid. Kisi ko na bataye.
        Login karne ke liye OTP 482913 hai. Agar aapne request nahi kiya to ignore kare.
        प्रिय ग्राहक, आपका ओटीपी 482913 है। यह 5 मिनट के लिए मान्य है। कृपया इसे किसी के साथ साझा न करें।
        आपका लॉगिन कोड 482913 है। इसे किसी के साथ शेयर न करें।
        482913 आपका सत्यापन कोड है। 10 मिनट में एक्सपायर होगा।
        Dear customer, aapka OTP 482913 hai. Kripya kisi ko na bataye.
        Aapka OTP 482913 hai jo 5 min me expire hoga.
    """)
}
